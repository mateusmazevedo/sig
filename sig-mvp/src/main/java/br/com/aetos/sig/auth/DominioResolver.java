package br.com.aetos.sig.auth;

import java.util.Locale;
import java.util.regex.Pattern;

/** Descobre o subdominio do municipio: o informado pelo cliente ou, na falta dele, o do Host. */
public final class DominioResolver {

    /** Rotulo DNS: minusculas, digitos e hifen, sem hifen nas pontas, ate 63 caracteres. */
    public static final String REGEX = "^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$";
    private static final Pattern VALIDO = Pattern.compile(REGEX);

    private DominioResolver() {}

    public static boolean valido(String dominio) {
        return dominio != null && VALIDO.matcher(dominio).matches();
    }

    /**
     * @param informado  subdominio enviado pelo cliente (tem prioridade)
     * @param host       Host da requisicao
     * @param dominioBase dominio do SIG (ex.: "sig.exemplo.gov.br"); so com ele o Host identifica um
     *                   municipio, porque sem conhecer a base nao ha como saber onde o subdominio termina
     * @return o subdominio, ou null se nao houver um valido
     */
    public static String efetivo(String informado, String host, String dominioBase) {
        if (informado != null && !informado.isBlank()) {
            String d = informado.trim().toLowerCase(Locale.ROOT);
            return valido(d) ? d : null;
        }
        if (host == null || dominioBase == null || dominioBase.isBlank()) return null;
        String sufixo = "." + dominioBase.trim().toLowerCase(Locale.ROOT);
        String h = host.toLowerCase(Locale.ROOT);
        if (!h.endsWith(sufixo)) return null;
        String rotulo = h.substring(0, h.length() - sufixo.length());
        return valido(rotulo) ? rotulo : null; // "a.b.base" (dois niveis) nao e municipio
    }
}
