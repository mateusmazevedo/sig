package br.com.aetos.sig.escalonamento;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Contrato do painel de alertas do Anti-Gaveta: o que saiu de cobranca e o que ja chegou (ou nao) ao canal.
 * Nada aqui e interno: sem tenant, sem chave de idempotencia, sem payload bruto.
 */
public final class AlertasAntiGavetaDto {

    private AlertasAntiGavetaDto() {}

    /**
     * So as contagens, sem nenhum processo nominal. E a unica parte do painel do Anti-Gaveta que pode ir ao cache
     * do service worker (ROTAS_PAINEL): o numero do processo, a mesa e o destinatario NUNCA entram aqui.
     *
     * @param geradoEm          quando a resposta foi montada
     * @param processosTravados processos que ainda estao na mesma passagem de uma cobranca emitida
     * @param cobrancas24h      cobrancas emitidas nas ultimas 24 h
     * @param aguardandoEntrega eventos de cobranca ainda nao entregues ao canal
     */
    public record Resumo(
            Instant geradoEm,
            long processosTravados,
            long cobrancas24h,
            long aguardandoEntrega) {}

    /**
     * @param geradoEm          quando a resposta foi montada (o painel mostra "atualizado as ...")
     * @param processosTravados processos que ainda estao na mesma passagem de uma cobranca emitida
     * @param cobrancas24h      cobrancas emitidas nas ultimas 24 h
     * @param aguardandoEntrega eventos de cobranca ainda nao entregues ao canal
     * @param itens             ultimas cobrancas emitidas, da mais recente para a mais antiga
     */
    public record Alertas(
            Instant geradoEm,
            long processosTravados,
            long cobrancas24h,
            long aguardandoEntrega,
            List<Item> itens) {}

    /**
     * @param situacaoEntrega ENTREGUE (publicado), COM_ERRO (tentando de novo, com motivo) ou PENDENTE (ainda na fila)
     * @param motivoErro      texto para o gestor quando COM_ERRO; nulo nos demais casos
     * @param aindaNaMesa     true se o processo continua na passagem que gerou a cobranca
     */
    public record Item(
            UUID disparoId,
            UUID processoId,
            String numero,
            String tipo,
            String prioridade,
            String mesa,
            String statusAtual,
            int degrau,
            int horasLimite,
            String papelCobrado,
            String canal,
            Instant disparadoEm,
            Instant entrouNaMesaEm,
            boolean aindaNaMesa,
            String situacaoEntrega,
            String motivoErro,
            Instant entregueEm) {}
}
