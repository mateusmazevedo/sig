package br.com.aetos.sig.risco;

import java.util.List;

/**
 * Uma regra do Escudo de Risco. Cada regra e um bean: para somar uma nova (LRF, vigencia, certidoes...), basta
 * criar a classe e anota-la com @Component; o EscudoDeRiscoService recebe todas.
 * A regra so DESCREVE o risco (lista vazia = nada a apontar); quem bloqueia e o fluxo, pela condicao da aresta.
 */
public interface RegraDeRisco {

    List<Achado> avaliar(ContextoDeRisco contexto);
}
