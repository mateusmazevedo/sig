package br.com.aetos.sig.dashboard;

import br.com.aetos.sig.contrato.Contrato;
import br.com.aetos.sig.contrato.ContratoRepository;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;

/**
 * Consolida os indicadores do painel do prefeito.
 *
 * Isolamento: o municipio vem do TenantContext e entra explicitamente nas consultas proprias (tenant_id = ?).
 * As consultas de contrato passam pelo RLS da sessao (app.tenant_id, definido pelo TenantAwareJpaTransactionManager),
 * entao um municipio nunca enxerga os contratos de outro, mesmo se a condicao fosse esquecida.
 */
@Service
@RequiredArgsConstructor
public class DashboardService {

    /**
     * Autorizados no mes: itens que NAO foram ejetados (FALHA fica de fora) de lotes com autorizado_em no intervalo.
     * count(DISTINCT) porque o mesmo processo nao deve contar duas vezes.
     */
    static final String SQL_VOLUME_MES = """
            SELECT count(DISTINCT a.processo_id)
              FROM assinatura a
              JOIN assinatura_lote l ON l.tenant_id = a.tenant_id AND l.id = a.lote_id
             WHERE a.tenant_id = ?
               AND a.estado IN ('PENDENTE', 'ASSINADO')
               AND l.autorizado_em >= ?
               AND l.autorizado_em < ?
            """;

    private final ContratoRepository contratos;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    @Transactional(readOnly = true)
    public DashboardDto.Resumo resumo() {
        UUID tenant = TenantContext.require();
        LocalDate hoje = LocalDate.now(clock);
        return new DashboardDto.Resumo(
                hoje,
                riscoParalisacao(hoje),
                volumeDoMes(tenant, hoje));
    }

    DashboardDto.RiscoParalisacao riscoParalisacao(LocalDate hoje) {
        return faixas(
                contratos.countByStatusAndVigenciaFimAtualBetween(Contrato.Status.VIGENTE, hoje, hoje.plusDays(30)),
                contratos.countByStatusAndVigenciaFimAtualBetween(Contrato.Status.VIGENTE, hoje, hoje.plusDays(60)),
                contratos.countByStatusAndVigenciaFimAtualBetween(Contrato.Status.VIGENTE, hoje, hoje.plusDays(90)),
                contratos.countByStatusAndVigenciaFimAtualBefore(Contrato.Status.VIGENTE, hoje));
    }

    /**
     * O repositorio conta ACUMULADO (ate 30 esta contido em ate 60, que esta contido em ate 90).
     * Para o gestor, cada faixa so vale o que e dela: a diferenca entre os acumulados.
     */
    static DashboardDto.RiscoParalisacao faixas(long ate30, long ate60, long ate90, long vencidos) {
        return new DashboardDto.RiscoParalisacao(ate30, ate60 - ate30, ate90 - ate60, ate90, vencidos);
    }

    DashboardDto.VolumeDespachos volumeDoMes(UUID tenant, LocalDate hoje) {
        YearMonth mes = YearMonth.from(hoje);
        Instant inicio = mes.atDay(1).atStartOfDay(clock.getZone()).toInstant();
        Instant fim = mes.plusMonths(1).atDay(1).atStartOfDay(clock.getZone()).toInstant();
        Long processos = jdbc.queryForObject(SQL_VOLUME_MES, Long.class, tenant, Timestamp.from(inicio), Timestamp.from(fim));
        return new DashboardDto.VolumeDespachos(mes, processos == null ? 0 : processos);
    }
}
