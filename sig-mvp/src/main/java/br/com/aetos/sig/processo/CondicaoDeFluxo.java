package br.com.aetos.sig.processo;

import br.com.aetos.sig.risco.AvaliacaoDeRisco;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;

/**
 * Avalia a "condicao" de uma aresta do fluxo: {"campo": "valor"|"risco", "op": ">=", "<", ">", "<=", "==", "!=", "valor": ...}.
 * O banco so garante que a aresta EXISTE; escolher entre arestas e barrar por risco e coisa do Java.
 *
 * Resposta de tres valores, de proposito: se o dado necessario nao existe (processo sem valor), a condicao e
 * INDETERMINADA, e quem chama decide. Nunca se escolhe um destino as cegas.
 */
final class CondicaoDeFluxo {

    private CondicaoDeFluxo() {}

    enum Resultado { ATENDIDA, NAO_ATENDIDA, INDETERMINADA }

    static Resultado avaliar(Map<String, Object> condicao, Processo processo, AvaliacaoDeRisco risco) {
        if (condicao == null || condicao.isEmpty()) return Resultado.ATENDIDA;
        String campo = String.valueOf(condicao.get("campo"));
        String op = String.valueOf(condicao.get("op"));
        Object esperado = condicao.get("valor");

        return switch (campo) {
            case "valor" -> {
                BigDecimal atual = processo.getValorEnvolvido();
                if (atual == null || esperado == null) yield Resultado.INDETERMINADA;
                yield comparar(atual.compareTo(new BigDecimal(esperado.toString())), op);
            }
            case "risco" -> {
                if (risco == null || esperado == null) yield Resultado.INDETERMINADA;
                yield switch (op) {
                    case "==" -> bool(risco.nivel().name().equals(esperado.toString()));
                    case "!=" -> bool(!risco.nivel().name().equals(esperado.toString()));
                    default -> Resultado.INDETERMINADA;
                };
            }
            default -> Resultado.INDETERMINADA;
        };
    }

    /** O campo que a condicao consulta (para saber se vale a pena calcular o risco). */
    static Optional<String> campo(Map<String, Object> condicao) {
        return condicao == null ? Optional.empty() : Optional.ofNullable(condicao.get("campo")).map(Object::toString);
    }

    private static Resultado comparar(int cmp, String op) {
        return switch (op) {
            case ">=" -> bool(cmp >= 0);
            case ">" -> bool(cmp > 0);
            case "<=" -> bool(cmp <= 0);
            case "<" -> bool(cmp < 0);
            case "==" -> bool(cmp == 0);
            case "!=" -> bool(cmp != 0);
            default -> Resultado.INDETERMINADA;
        };
    }

    private static Resultado bool(boolean b) {
        return b ? Resultado.ATENDIDA : Resultado.NAO_ATENDIDA;
    }
}
