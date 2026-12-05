package br.com.aetos.sig.fiscal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Respostas dos modulos fiscais. Tudo agregado por competencia (1o dia do mes); nada nominal. */
public final class FiscalDto {

    private FiscalDto() {}

    /**
     * {@code lancadoMes} e {@code inadimplenciaPct} so existem quando a fonte tem lancamento informado (senao nulos):
     * inadimplencia do mes = (lancado - arrecadado) / lancado, em %, nunca negativa.
     */
    public record Receita(String fonte, BigDecimal previsaoAnual, BigDecimal metaMes, BigDecimal arrecadadoMes,
                          BigDecimal acumulado, BigDecimal acumuladoAnoAnterior, BigDecimal lancadoMes,
                          BigDecimal inadimplenciaPct) {}

    /** Lancado vs. arrecadado do mes, somando so as fontes com lancamento informado. */
    public record LancadoVsArrecadado(BigDecimal lancado, BigDecimal arrecadado, BigDecimal naoArrecadado,
                                      BigDecimal inadimplenciaPct) {}

    public record Caixa(String origem, boolean vinculado, BigDecimal saldo) {}

    /** {@code lancadoVsArrecadado} e nulo enquanto nenhuma fonte tiver lancamento informado. */
    public record Arrecadacao(LocalDate competencia, List<Receita> receitas, List<Caixa> caixa,
                              BigDecimal obrigacoesAPagar, LancadoVsArrecadado lancadoVsArrecadado) {}

    /** Uma fatia da divida ativa (tributo, faixa ou bairro): saldo, quanto pesa no total e o que foi recuperado. */
    public record DividaFatia(String chave, int inscricoes, BigDecimal saldoAberto, BigDecimal recuperado,
                              BigDecimal participacaoPct, BigDecimal recuperacaoPct) {}

    /** Cruzamento tributo x faixa de atraso (para o grafico empilhado). */
    public record DividaCelula(String tributo, String faixa, BigDecimal saldoAberto) {}

    /**
     * Divida ativa agregada da competencia. {@code taxaRecuperacaoPct} = recuperado / (saldo em aberto + recuperado);
     * {@code concentracaoTop3Pct} = quanto dos tres maiores bairros no saldo em aberto; {@code vencidaAcima365Pct} =
     * parte do saldo com mais de 1 ano (a que mais perde valor e esta mais perto da prescricao).
     */
    public record DividaAtiva(LocalDate competencia, int inscricoes, BigDecimal saldoAberto, BigDecimal recuperado,
                              BigDecimal taxaRecuperacaoPct, BigDecimal concentracaoTop3Pct, BigDecimal acima365Pct,
                              List<DividaFatia> porTributo, List<DividaFatia> porFaixa, List<DividaFatia> porBairro,
                              List<DividaCelula> matriz) {}

    public record Execucao(java.util.UUID secretariaId, String secretaria, BigDecimal dotacaoAtualizada, BigDecimal empenhado,
                           BigDecimal liquidado, BigDecimal pago) {}

    public record Minimo(String area, String fundamento, BigDecimal minimoPct, BigDecimal aplicadoPct) {}

    public record ExecucaoOrcamentaria(LocalDate competencia, List<Execucao> secretarias, List<Minimo> minimos) {}

    public record FolhaUnidade(java.util.UUID secretariaId, String secretaria, int servidores, BigDecimal bruto, BigDecimal encargos,
                               BigDecimal liquido, BigDecimal brutoMesAnterior) {}

    public record FolhaVinculo(String vinculo, int servidores, BigDecimal bruto) {}

    /**
     * Despesa de pessoal sobre a RCL, vinda da apuracao da LRF (nao e recalculada aqui). Os tres limites estao em
     * % DA RCL: alerta = limite x alertaPct/100 (48,6 com 54 e 90), prudencial idem (51,3 com 95).
     */
    public record Pessoal(LocalDate competenciaLrf, BigDecimal percentual, BigDecimal limitePct,
                          BigDecimal alertaPct, BigDecimal prudencialPct) {}

    /** {@code pessoal} e nulo enquanto o municipio nao tiver apuracao da LRF. */
    public record Folha(LocalDate competencia, List<FolhaUnidade> secretarias, List<FolhaVinculo> vinculos,
                        Pessoal pessoal) {}
}
