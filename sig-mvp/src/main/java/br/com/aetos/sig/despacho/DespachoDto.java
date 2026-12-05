package br.com.aetos.sig.despacho;

import br.com.aetos.sig.processo.ProcessoService.AcaoDisponivel;
import br.com.aetos.sig.risco.AvaliacaoDeRisco;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class DespachoDto {

    private DespachoDto() {}

    /** O contrato de que trata o processo, no tamanho de um card. */
    public record ContratoResumo(UUID id, String numero, String objeto, String fornecedor, String secretaria) {}

    /** Um card da fila: o processo, o que esta em jogo, o semaforo e o que o usuario pode fazer. */
    public record Item(UUID processoId, String numero, String tipo, String assunto, String prioridade,
                       String statusAtual, String mesaAtual, Instant entrouNaMesaEm, Instant prazoFinal,
                       boolean atrasado, BigDecimal valor, ContratoResumo contrato,
                       AvaliacaoDeRisco risco, List<AcaoDisponivel> acoes) {}

    /** total = quantos aguardam o usuario (pode ser maior que itens.size(), limitado pelo parametro limite). */
    public record Fila(long total, List<Item> itens) {}
}
