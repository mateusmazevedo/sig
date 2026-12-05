package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.shared.tenant.TenantCatalogoRepository;
import br.com.aetos.sig.shared.tenant.TenantContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Relay do Transactional Outbox do Anti-Gaveta: pega os eventos ESCALONAMENTO_COBRANCA ainda nao entregues,
 * resolve o destinatario (o usuario com o papel cobrado, ativo, com WhatsApp) e entrega ao webhook do n8n.
 *
 * Estados de entrega (tudo em evento_outbox, o conteudo nunca muda):
 *   - ENTREGUE:  HTTP 2xx do n8n -> publicado_em preenchido.
 *   - COM_ERRO:  falha de envio (timeout, rede, non-2xx) ou sem destinatario -> tentativas++, ultimo_erro
 *                com um codigo curto (sem URL nem token), nova tentativa em 15 min, ate MAX_TENTATIVAS.
 *   - PENDENTE:  SIG_N8N_WEBHOOK_URL nao configurada -> o relay nao toca no evento (nao gasta tentativa).
 *
 * Entrega transacional: publicado_em so e marcado na MESMA transacao do lote. Se o commit falhar depois do
 * envio, o evento volta a ser entregue no proximo ciclo com a MESMA Idempotency-Key (chave_idempotencia).
 * Cada municipio roda na sua transacao; FOR UPDATE SKIP LOCKED deixa duas instancias pegarem lotes diferentes.
 *
 * Ao primeiro erro de envio o lote para: webhook fora do ar nao deve segurar 50 timeouts seguidos.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "sig.anti-gaveta.ativo", havingValue = "true", matchIfMissing = true)
public class AntiGavetaRelay {

    static final int MAX_TENTATIVAS = 10;
    static final int TAMANHO_LOTE = 50;
    static final Duration ESPERA_NOVA_TENTATIVA = Duration.ofMinutes(15);
    static final String ERRO_SEM_DESTINATARIO = "SEM_DESTINATARIO_COM_TELEFONE";
    static final String ERRO_PAYLOAD = "PAYLOAD_INVALIDO";
    static final String ERRO_TIMEOUT_OU_REDE = "TIMEOUT_OU_REDE";
    static final int TAMANHO_MAX_ERRO = 1000;
    /** DDI do Brasil: acrescentado so no envio, nunca gravado no cadastro. */
    static final String DDI_BRASIL = "55";

    static final String SQL_PENDENTES = """
            SELECT id, payload, tentativas, chave_idempotencia
              FROM evento_outbox
             WHERE tipo = ?
               AND publicado_em IS NULL
               AND tentativas < ?
               AND proxima_tentativa_em <= CAST(? AS timestamptz)
             ORDER BY proxima_tentativa_em, criado_em
             LIMIT ?
               FOR UPDATE SKIP LOCKED
            """;

    /** Usuarios ativos do municipio com o papel cobrado e um celular cadastrado. */
    static final String SQL_DESTINATARIOS = """
            SELECT u.nome, u.telefone_whatsapp
              FROM usuario u
              JOIN usuario_perfil up ON up.usuario_id = u.id AND up.tenant_id = u.tenant_id
              JOIN perfil p          ON p.id = up.perfil_id AND p.tenant_id = u.tenant_id
             WHERE p.codigo = ?
               AND u.ativo
               AND u.telefone_whatsapp IS NOT NULL
             ORDER BY u.nome
            """;

    static final String SQL_PUBLICAR = "UPDATE evento_outbox SET publicado_em = now() WHERE id = ?";

    static final String SQL_REAGENDAR = """
            UPDATE evento_outbox
               SET tentativas = tentativas + 1,
                   ultimo_erro = ?,
                   proxima_tentativa_em = CAST(? AS timestamptz)
             WHERE id = ?
            """;

    private record Pendente(UUID id, String payload, int tentativas, String chaveIdempotencia) {}

    private record Destinatario(String nome, String telefone) {}

    private enum Resultado { ENTREGUE, FALHOU_EVENTO, FALHOU_ENVIO }

    private final TenantCatalogoRepository tenants;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final TransactionTemplate transacao;
    private final N8nWebhookClient webhook;
    private final AtomicBoolean avisouSemWebhook = new AtomicBoolean(false);

    public AntiGavetaRelay(TenantCatalogoRepository tenants, JdbcTemplate jdbc, ObjectMapper mapper,
                           Clock clock, PlatformTransactionManager transactionManager, N8nWebhookClient webhook) {
        this.tenants = tenants;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
        this.transacao = new TransactionTemplate(transactionManager);
        this.webhook = webhook;
    }

    @Scheduled(fixedDelayString = "${sig.anti-gaveta.relay.intervalo:PT1M}",
               initialDelayString = "${sig.anti-gaveta.relay.atraso-inicial:PT30S}")
    public void entregar() {
        if (!webhook.configurado()) {
            // espera limpa: os eventos continuam pendentes, sem tentativa gasta. Avisa uma vez por processo.
            if (avisouSemWebhook.compareAndSet(false, true)) {
                log.warn("Anti-gaveta relay em espera: SIG_N8N_WEBHOOK_URL nao configurada. "
                        + "As cobrancas ficam pendentes ate o webhook ser configurado.");
            }
            return;
        }
        avisouSemWebhook.set(false);
        for (UUID tenant : tenants.idsAtivos()) {
            entregarMunicipio(tenant);
        }
    }

    void entregarMunicipio(UUID tenant) {
        TenantContext.set(tenant);
        try {
            Integer publicados = transacao.execute(status -> processarLote(clock.instant()));
            if (publicados != null && publicados > 0) {
                log.info("Anti-gaveta relay: {} evento(s) entregue(s) no municipio {}", publicados, tenant);
            }
        } catch (RuntimeException e) {
            // a transacao do lote foi desfeita: os eventos continuam pendentes para o proximo ciclo
            log.error("Anti-gaveta relay: falha na entrega do municipio {}", tenant, e);
        } finally {
            TenantContext.clear();
        }
    }

    /** Roda dentro da transacao do municipio (tenant ja definido). Devolve quantos eventos foram entregues. */
    int processarLote(Instant agora) {
        List<Pendente> lote = jdbc.query(SQL_PENDENTES,
                (rs, i) -> new Pendente(rs.getObject("id", UUID.class), rs.getString("payload"),
                        rs.getInt("tentativas"), rs.getString("chave_idempotencia")),
                AntiGavetaService.TIPO_EVENTO, MAX_TENTATIVAS, Timestamp.from(agora), TAMANHO_LOTE);

        int publicados = 0;
        for (Pendente evento : lote) {
            Resultado r = entregar(evento, agora);
            if (r == Resultado.ENTREGUE) {
                publicados++;
            } else if (r == Resultado.FALHOU_ENVIO) {
                break; // webhook indisponivel: os demais seguem pendentes para o proximo ciclo
            }
        }
        return publicados;
    }

    private Resultado entregar(Pendente evento, Instant agora) {
        String envio;
        try {
            JsonNode corpo = mapper.readTree(evento.payload());
            String papel = corpo.path("cobrarPapel").asText();
            List<Destinatario> destinos = destinatarios(papel);
            if (destinos.isEmpty()) {
                log.warn("Anti-gaveta relay: nenhum usuario ativo com papel {} e WhatsApp cadastrado; "
                        + "evento {} segue pendente", papel, evento.id());
                reagendar(evento, ERRO_SEM_DESTINATARIO, agora);
                return Resultado.FALHOU_EVENTO;
            }
            envio = mapper.writeValueAsString(montarEnvio(corpo, destinos));
        } catch (JsonProcessingException e) {
            log.error("Anti-gaveta relay: payload do evento {} nao pode ser lido", evento.id(), e);
            reagendar(evento, ERRO_PAYLOAD, agora);
            return Resultado.FALHOU_EVENTO;
        }

        try {
            webhook.enviar(evento.chaveIdempotencia(), envio);
        } catch (RestClientException e) {
            // o erro vai ao banco SEM a URL (a query string pode carregar segredo) e sem o corpo enviado
            String motivo = descreverErro(e);
            log.warn("Anti-gaveta relay: envio do evento {} falhou ({}); nova tentativa depois", evento.id(), motivo);
            reagendar(evento, motivo, agora);
            return Resultado.FALHOU_ENVIO;
        }
        jdbc.update(SQL_PUBLICAR, evento.id());
        return Resultado.ENTREGUE;
    }

    private List<Destinatario> destinatarios(String papel) {
        return jdbc.query(SQL_DESTINATARIOS,
                (rs, i) -> new Destinatario(rs.getString("nome"), rs.getString("telefone_whatsapp")), papel);
    }

    private void reagendar(Pendente evento, String erro, Instant agora) {
        String erroLimitado = erro.length() > TAMANHO_MAX_ERRO ? erro.substring(0, TAMANHO_MAX_ERRO) : erro;
        jdbc.update(SQL_REAGENDAR, erroLimitado, Timestamp.from(agora.plus(ESPERA_NOVA_TENTATIVA)), evento.id());
        if (evento.tentativas() + 1 >= MAX_TENTATIVAS) {
            log.error("Anti-gaveta relay: evento {} esgotou as {} tentativas ({}); precisa de intervencao manual",
                    evento.id(), MAX_TENTATIVAS, erroLimitado);
        }
    }

    /** Codigo curto e sem segredo para a coluna ultimo_erro e para o log. */
    static String descreverErro(RestClientException e) {
        if (e instanceof HttpStatusCodeException http) {
            return "HTTP_" + http.getStatusCode().value();
        }
        if (e instanceof ResourceAccessException) {
            return ERRO_TIMEOUT_OU_REDE;
        }
        return "FALHA_ENVIO_" + e.getClass().getSimpleName().toUpperCase(Locale.ROOT);
    }

    /** Monta o corpo que vai para o n8n. Chaves em ordem fixa, para o mesmo fato sair sempre do mesmo jeito. */
    private static Map<String, Object> montarEnvio(JsonNode corpo, List<Destinatario> destinos) {
        String numero = corpo.path("numero").asText();
        long horas = corpo.path("horasParado").asLong();
        String mesa = corpo.path("mesa").asText();
        int degrau = corpo.path("degrau").asInt();
        String papel = corpo.path("cobrarPapel").asText();

        List<Map<String, String>> alvos = destinos.stream()
                .map(d -> {
                    Map<String, String> alvo = new LinkedHashMap<>();
                    alvo.put("nome", d.nome());
                    alvo.put("telefone", DDI_BRASIL + d.telefone());
                    return alvo;
                })
                .toList();

        Map<String, Object> envio = new LinkedHashMap<>();
        envio.put("evento", AntiGavetaService.TIPO_EVENTO);
        envio.put("disparoId", corpo.path("disparoId").asText());
        envio.put("processo", numero);
        envio.put("horasParado", horas);
        envio.put("mesa", mesa);
        envio.put("degrau", degrau);
        envio.put("papelCobrado", papel);
        envio.put("destinatarios", alvos);
        envio.put("mensagem", "Processo %s parado há %d h na mesa %s. Cobrança de nível %d para %s."
                .formatted(numero, horas, mesa, degrau, papel));
        envio.put("canal", corpo.path("canal").asText());
        return envio;
    }
}
