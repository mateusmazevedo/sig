package br.com.aetos.sig.executivo;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class LrfDto {

    private LrfDto() {}

    /**
     * @param competencia       primeiro dia do mes da apuracao
     * @param percentualPessoal despesa de pessoal / RCL dos ultimos 12 meses, em %
     * @param limitePct         limite maximo do Executivo (54)
     * @param alertaPct         % DO LIMITE em que o alerta dispara (90 => 48,6% da RCL)
     * @param prudencialPct     % DO LIMITE do limite prudencial (95 => 51,3% da RCL)
     * @param folgaReais        quanto ainda cabe sob o limite, em R$ (negativo = excedido)
     */
    public record Resumo(
            LocalDate competencia,
            BigDecimal percentualPessoal,
            BigDecimal limitePct,
            BigDecimal alertaPct,
            BigDecimal prudencialPct,
            NivelLrf nivel,
            BigDecimal rcl12m,
            BigDecimal despesaPessoal12m,
            BigDecimal folgaReais) {}

    /** Um mes do historico da LRF (para os sparklines): percentual de pessoal sobre a RCL. */
    public record Ponto(java.time.LocalDate competencia, BigDecimal percentualPessoal) {}
}
