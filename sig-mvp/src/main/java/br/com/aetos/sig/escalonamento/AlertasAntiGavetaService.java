package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.escalonamento.AlertasAntiGavetaDto.Alertas;
import br.com.aetos.sig.escalonamento.AlertasAntiGavetaDto.Item;
import br.com.aetos.sig.escalonamento.AlertasAntiGavetaDto.Resumo;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Leitura do painel de alertas do Anti-Gaveta (so leitura: quem emite e o {@link AntiGavetaService}).
 *
 * Isolamento: o municipio vem do TenantContext e entra explicitamente em TODAS as consultas (tenant_id = ?).
 * A transacao e readOnly e roda sob o TenantAwareJpaTransactionManager, que define app.tenant_id na sessao:
 * o RLS das tres tabelas tambem barra qualquer linha de outro municipio, mesmo se a condicao fosse esquecida.
 */
@Service
@RequiredArgsConstructor
public class AlertasAntiGavetaService {

    static final int LIMITE_ITENS = 20;
    static final String MOTIVO_SEM_DESTINATARIO = "Nenhum usuário com esse papel tem WhatsApp cadastrado";
    static final String MOTIVO_PADRAO = "Falha no envio; nova tentativa agendada";

    /** Tres contagens numa ida ao banco. Parametros, nesta ordem: tenant, inicio das 24 h, tenant, tenant, tipo do evento. */
    static final String SQL_RESUMO = """
            SELECT
              (SELECT count(*) FROM escalonamento_disparo d
                WHERE d.tenant_id = ? AND d.disparado_em >= ?)                       AS cobrancas_24h,
              (SELECT count(DISTINCT d.processo_id) FROM escalonamento_disparo d
                 JOIN processo p ON p.tenant_id = d.tenant_id AND p.id = d.processo_id
                WHERE d.tenant_id = ? AND p.entrou_na_mesa_em = d.entrou_na_mesa_em) AS processos_travados,
              (SELECT count(*) FROM evento_outbox o
                WHERE o.tenant_id = ? AND o.tipo = ? AND o.publicado_em IS NULL)     AS aguardando_entrega
            """;

    static final String SQL_ITENS = """
            SELECT d.id                       AS disparo_id,
                   d.disparado_em,
                   d.entrou_na_mesa_em,
                   p.id                       AS processo_id,
                   p.numero,
                   p.tipo,
                   p.prioridade,
                   p.status_atual,
                   p.mesa_atual,
                   pol.degrau,
                   pol.horas_limite,
                   pol.papel_cobrado,
                   pol.canal,
                   (p.entrou_na_mesa_em = d.entrou_na_mesa_em) AS ainda_na_mesa,
                   o.publicado_em,
                   o.ultimo_erro
              FROM escalonamento_disparo d
              JOIN processo p
                ON p.tenant_id = d.tenant_id AND p.id = d.processo_id
              JOIN escalonamento_politica pol
                ON pol.tenant_id = d.tenant_id AND pol.id = d.politica_id
              LEFT JOIN evento_outbox o
                ON o.tenant_id = d.tenant_id
               AND o.tipo = ?
               AND o.chave_idempotencia = 'escalonamento:' || CAST(d.id AS text)
             WHERE d.tenant_id = ?
             ORDER BY d.disparado_em DESC
             LIMIT ?
            """;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** So as contagens do municipio do token. Nada nominal. */
    @Transactional(readOnly = true)
    public Resumo resumo() {
        UUID tenant = TenantContext.require();
        Instant agora = clock.instant();
        Timestamp inicio24h = Timestamp.from(agora.minusSeconds(24 * 3600));

        return jdbc.queryForObject(SQL_RESUMO,
                (rs, i) -> new Resumo(agora, rs.getLong("processos_travados"), rs.getLong("cobrancas_24h"),
                        rs.getLong("aguardando_entrega")),
                tenant, inicio24h, tenant, tenant, AntiGavetaService.TIPO_EVENTO);
    }

    /** Contagens e as ultimas cobrancas com nome de processo. Nunca vai ao cache do service worker. */
    @Transactional(readOnly = true)
    public Alertas listar() {
        UUID tenant = TenantContext.require();
        Resumo c = resumo();

        List<Item> itens = jdbc.query(SQL_ITENS,
                (rs, i) -> mapear(rs),
                AntiGavetaService.TIPO_EVENTO, tenant, LIMITE_ITENS);

        return new Alertas(c.geradoEm(), c.processosTravados(), c.cobrancas24h(), c.aguardandoEntrega(), itens);
    }

    static Item mapear(ResultSet rs) throws SQLException {
        Timestamp publicadoEm = rs.getTimestamp("publicado_em");
        String erro = rs.getString("ultimo_erro");
        String situacao;
        String motivo = null;
        if (publicadoEm != null) {
            situacao = "ENTREGUE";
        } else if (erro != null) {
            situacao = "COM_ERRO";
            motivo = motivoDe(erro);
        } else {
            situacao = "PENDENTE";
        }
        return new Item(
                rs.getObject("disparo_id", UUID.class),
                rs.getObject("processo_id", UUID.class),
                rs.getString("numero"),
                rs.getString("tipo"),
                rs.getString("prioridade"),
                rs.getString("mesa_atual"),
                rs.getString("status_atual"),
                rs.getInt("degrau"),
                rs.getInt("horas_limite"),
                rs.getString("papel_cobrado"),
                rs.getString("canal"),
                rs.getTimestamp("disparado_em").toInstant(),
                rs.getTimestamp("entrou_na_mesa_em").toInstant(),
                rs.getBoolean("ainda_na_mesa"),
                situacao,
                motivo,
                publicadoEm == null ? null : publicadoEm.toInstant());
    }

    /** Traduz o codigo gravado pelo relay em texto para o gestor. Codigo desconhecido vira a mensagem padrao. */
    static String motivoDe(String codigo) {
        return switch (codigo) {
            case AntiGavetaRelay.ERRO_SEM_DESTINATARIO -> MOTIVO_SEM_DESTINATARIO;
            default -> MOTIVO_PADRAO;
        };
    }
}
