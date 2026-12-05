package br.com.aetos.sig.dashboard;

import java.time.LocalDate;
import java.time.YearMonth;

/** Resumo do painel do prefeito: tudo o que a tela inicial precisa, numa chamada so. */
public final class DashboardDto {

    private DashboardDto() {
    }

    public record Resumo(
            LocalDate referencia,
            RiscoParalisacao riscoParalisacao,
            VolumeDespachos volumeDespachosMes) {
    }

    /**
     * Contratos VIGENTES por faixa de vencimento. As faixas sao SEPARADAS: nenhum contrato conta duas vezes
     * (ate30 + de31a60 + de61a90 = total). {@code vencidosSemEncerramento}: vigencia ja passou e nao foi encerrada.
     */
    public record RiscoParalisacao(
            long ate30Dias,
            long de31a60Dias,
            long de61a90Dias,
            long total,
            long vencidosSemEncerramento) {
    }

    /**
     * Processos que o executivo AUTORIZOU no mes vigente: itens nao ejetados (PENDENTE ou ASSINADO) de lotes
     * autorizados. O pacote do Gov.br ainda nao confirma a assinatura, entao o item segue PENDENTE depois de autorizado.
     */
    public record VolumeDespachos(YearMonth mes, long processos) {
    }
}
