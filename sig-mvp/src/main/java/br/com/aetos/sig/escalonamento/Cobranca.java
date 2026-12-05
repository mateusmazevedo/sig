package br.com.aetos.sig.escalonamento;

import java.time.Instant;
import java.util.UUID;

/**
 * Um processo que passou do limite de um degrau e ainda nao foi cobrado por ele nesta passagem.
 *
 * @param entrouNaMesaEm  inicio da passagem atual: junto com o degrau, identifica a cobranca (evita spam)
 */
public record Cobranca(
        UUID processoId,
        String numero,
        String tipo,
        String statusAtual,
        String mesaAtual,
        String prioridade,
        Instant entrouNaMesaEm,
        UUID politicaId,
        int degrau,
        int horasLimite,
        String papelCobrado,
        String canal) {}
