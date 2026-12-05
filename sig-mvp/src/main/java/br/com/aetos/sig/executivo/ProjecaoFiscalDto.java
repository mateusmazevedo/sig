package br.com.aetos.sig.executivo;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Projecoes do Termometro Fiscal: o que vai acontecer se o ritmo atual continuar. Tudo em % ou R$ do municipio. */
public final class ProjecaoFiscalDto {

    private ProjecaoFiscalDto() {}

    /** SEGURO: sem risco visivel; ATENCAO: pede acompanhamento; CRITICO: exige decisao agora. */
    public enum Risco { SEGURO, ATENCAO, CRITICO }

    /**
     * Quando a despesa com pessoal cruza um limiar. {@code meses}: 0 = ja cruzou; nulo = nao cruza no horizonte
     * de projecao (tendencia estavel ou de queda, ou alem de 24 meses). {@code previsto}: 1o dia do mes previsto.
     */
    public record Cruzamento(BigDecimal limiarPct, Integer meses, LocalDate previsto) {}

    /**
     * @param tendenciaPpMes variacao media do % de pessoal por mes (pontos percentuais), por regressao linear das
     *                       ultimas apuracoes; nulo com menos de 2 apuracoes
     * @param mesesAnalisados quantas apuracoes entraram na tendencia (confianca cresce com o numero)
     */
    public record Pessoal(LocalDate competencia, BigDecimal percentualAtual, BigDecimal tendenciaPpMes, int mesesAnalisados,
                          NivelLrf nivelAtual, Cruzamento prudencial, Cruzamento legal, BigDecimal percentualEm6Meses,
                          Risco risco, String mensagem) {}

    /**
     * Minimo constitucional (ensino 25%, saude 15%). {@code valorAAplicar}: quanto falta para atingir o minimo sobre a
     * base anual estimada (soma das previsoes anuais de receita do municipio; e uma estimativa, nao a base legal
     * exata), nulo se o municipio nao tem receitas carregadas. {@code situacao}: CUMPRIDO, MARGEM_CURTA ou A_CUMPRIR.
     */
    public record Minimo(String area, String fundamento, BigDecimal minimoPct, BigDecimal aplicadoPct, BigDecimal faltaPp,
                         BigDecimal valorAAplicar, BigDecimal valorPorMes, int mesesRestantes, String situacao,
                         Risco risco, String mensagem) {}

    public record Projecao(LocalDate referencia, Pessoal pessoal, List<Minimo> minimos, boolean baseEstimada) {}
}
