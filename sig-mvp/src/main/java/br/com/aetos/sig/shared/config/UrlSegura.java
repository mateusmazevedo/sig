package br.com.aetos.sig.shared.config;

import java.net.URI;
import java.util.Locale;

/**
 * Valida URLs de integracao externa na hora da configuracao (falha cedo, na subida da aplicacao).
 * Regra: https sempre; http so para localhost / 127.0.0.1 (desenvolvimento).
 *
 * A mensagem NUNCA repete a URL: ela pode carregar segredo na query string.
 */
public final class UrlSegura {

    private UrlSegura() {}

    public static void exigirHttpsOuLocal(String nomeDaPropriedade, String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(nomeDaPropriedade + " nao e uma URL valida");
        }
        String esquema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost();
        boolean local = host.equals("localhost") || host.equals("127.0.0.1");
        if (!("https".equals(esquema) || ("http".equals(esquema) && local))) {
            throw new IllegalStateException(nomeDaPropriedade + " deve ser https (http so para localhost)");
        }
    }
}
