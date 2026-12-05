package br.com.aetos.sig.secretaria;

import java.util.UUID;

/**
 * Ate onde o usuario da requisicao enxerga: o municipio inteiro ou so uma secretaria.
 *
 * @param restrito     true: so a secretaria {@code secretariaId}
 * @param secretariaId a secretaria do usuario; nulo com {@code restrito} = usuario de secretaria SEM secretaria
 *                     atribuida, que nao enxerga nada (falha fechada)
 */
public record Escopo(boolean restrito, UUID secretariaId) {

    public static final Escopo MUNICIPIO = new Escopo(false, null);

    /** Restrito e sem secretaria: nenhuma linha pode ser mostrada nem gravada. */
    public boolean semAcesso() {
        return restrito && secretariaId == null;
    }

    /** Pode agir sobre a secretaria informada? */
    public boolean permite(UUID secretaria) {
        return !restrito || (secretariaId != null && secretariaId.equals(secretaria));
    }
}
