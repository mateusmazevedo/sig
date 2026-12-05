package br.com.aetos.sig.risco;

import br.com.aetos.sig.contrato.Contrato;
import br.com.aetos.sig.processo.Processo;

/** O que uma regra enxerga: o processo e o contrato a que ele se refere (null se o processo nao tem contrato). */
public record ContextoDeRisco(Processo processo, Contrato contrato) {}
