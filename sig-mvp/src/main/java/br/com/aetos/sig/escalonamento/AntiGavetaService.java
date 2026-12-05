package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.shared.tenant.TenantContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Nucleo do Anti-Gaveta: detecta processos parados alem do limite de um degrau e grava, NA MESMA TRANSACAO,
 * o registro do disparo e o evento no outbox.
 *
 * Por que a transacao importa: se o disparo for gravado e o evento nao (ou o contrario), a cobranca se perde
 * ou se repete. Aqui ou os dois entram, ou nenhum entra. O evento so existe se o disparo for NOVO: o
 * INSERT ... ON CONFLICT DO NOTHING devolve vazio quando outro scanner ja cobrou esta passagem.
 *
 * Roda com o tenant definido pelo chamador (TenantContext); o RLS garante que so enxerga e grava as linhas
 * desse municipio. Nao ha como emitir cobranca de um municipio para outro.
 */
@Service
@RequiredArgsConstructor
public class AntiGavetaService {

    /**
     * Degraus vencidos sem disparo nesta passagem. Compara o inicio da passagem com "agora - limite" em horas
     * corridas (MVP). O NOT EXISTS e so um atalho de leitura: a garantia de nao repetir e o UNIQUE do disparo.
     */
    static final String SQL_CANDIDATOS = """
            SELECT p.id, p.numero, p.tipo, p.status_atual, p.mesa_atual, p.prioridade, p.entrou_na_mesa_em,
                   pol.id AS politica_id, pol.degrau, pol.horas_limite, pol.papel_cobrado, pol.canal
              FROM escalonamento_politica pol
              JOIN processo p
                ON p.tenant_id = pol.tenant_id
               AND p.tipo = pol.tipo
               AND p.status_atual = pol.status_atual
               AND (pol.prioridade IS NULL OR pol.prioridade = p.prioridade)
             WHERE pol.ativo
               AND p.entrou_na_mesa_em <= CAST(? AS timestamptz) - make_interval(hours => pol.horas_limite)
               AND NOT EXISTS (
                    SELECT 1 FROM escalonamento_disparo d
                     WHERE d.tenant_id = p.tenant_id
                       AND d.processo_id = p.id
                       AND d.politica_id = pol.id
                       AND d.entrou_na_mesa_em = p.entrou_na_mesa_em)
             ORDER BY p.entrou_na_mesa_em
             LIMIT 500
            """;

    static final String SQL_REGISTRAR_DISPARO = """
            INSERT INTO escalonamento_disparo (tenant_id, processo_id, politica_id, entrou_na_mesa_em)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (tenant_id, processo_id, politica_id, entrou_na_mesa_em) DO NOTHING
            RETURNING id
            """;

    static final String SQL_EVENTO = """
            INSERT INTO evento_outbox (tenant_id, tipo, agregado_tipo, agregado_id, chave_idempotencia, payload,
                                       criado_em, proxima_tentativa_em)
            VALUES (?, ?, 'PROCESSO', ?, ?, CAST(? AS jsonb), ?, ?)
            """;

    static final String TIPO_EVENTO = "ESCALONAMENTO_COBRANCA";

    private static final RowMapper<Cobranca> MAPEADOR = (rs, i) -> new Cobranca(
            rs.getObject("id", UUID.class),
            rs.getString("numero"),
            rs.getString("tipo"),
            rs.getString("status_atual"),
            rs.getString("mesa_atual"),
            rs.getString("prioridade"),
            rs.getTimestamp("entrou_na_mesa_em").toInstant(),
            rs.getObject("politica_id", UUID.class),
            rs.getInt("degrau"),
            rs.getInt("horas_limite"),
            rs.getString("papel_cobrado"),
            rs.getString("canal"));

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    /**
     * Varre o municipio do contexto e emite as cobrancas vencidas. Tudo o que ele grava vale ou cai junto.
     *
     * @return quantas cobrancas novas foram emitidas
     */
    @Transactional
    public int varrer(Instant agora) {
        UUID tenant = TenantContext.require();
        List<Cobranca> candidatas = jdbc.query(SQL_CANDIDATOS, MAPEADOR, Timestamp.from(agora));

        int emitidas = 0;
        for (Cobranca c : candidatas) {
            if (emitir(tenant, c, agora)) emitidas++;
        }
        return emitidas;
    }

    /** Disparo + evento, na transacao corrente. Devolve false se a passagem ja tinha sido cobrada. */
    boolean emitir(UUID tenant, Cobranca c, Instant agora) {
        List<UUID> novo = jdbc.queryForList(SQL_REGISTRAR_DISPARO, UUID.class,
                tenant, c.processoId(), c.politicaId(), Timestamp.from(c.entrouNaMesaEm()));
        if (novo.isEmpty()) return false;                       // conflito: outro scanner ja cobrou esta passagem

        UUID disparo = novo.get(0);
        jdbc.update(SQL_EVENTO,
                tenant, TIPO_EVENTO, c.processoId(),
                "escalonamento:" + disparo,                     // chave de idempotencia do evento
                payload(c, disparo, agora),
                Timestamp.from(agora), Timestamp.from(agora));
        return true;
    }

    private String payload(Cobranca c, UUID disparo, Instant agora) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("evento", TIPO_EVENTO);
        corpo.put("disparoId", disparo);
        corpo.put("processoId", c.processoId());
        corpo.put("numero", c.numero());
        corpo.put("tipo", c.tipo());
        corpo.put("prioridade", c.prioridade());
        corpo.put("mesa", c.mesaAtual());
        corpo.put("status", c.statusAtual());
        corpo.put("degrau", c.degrau());
        corpo.put("limiteHoras", c.horasLimite());
        corpo.put("horasParado", Duration.between(c.entrouNaMesaEm(), agora).toHours());
        corpo.put("cobrarPapel", c.papelCobrado());
        corpo.put("canal", c.canal());
        try {
            return json.writeValueAsString(corpo);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Nao foi possivel serializar o evento de cobranca", e);
        }
    }
}
