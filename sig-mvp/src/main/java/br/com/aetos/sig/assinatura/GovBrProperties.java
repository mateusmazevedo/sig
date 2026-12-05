package br.com.aetos.sig.assinatura;

import br.com.aetos.sig.shared.config.UrlSegura;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Configuracao do Gov.br (OAuth do signatario + API de assinatura). Tudo vem de variaveis de ambiente.
 *
 * Desligado por padrao (SIG_GOVBR_ATIVO=false). Enquanto faltar qualquer credencial, as portas do Gov.br
 * respondem 503 com o motivo exato (ver {@link #motivoNaoConfigurado()}): nada e chamado para fora.
 *
 * redirect-uri-modelo tem o marcador {subdominio}, porque cada municipio tem o seu callback:
 *   https://{subdominio}.<dominio-base>/api/v1/assinatura/govbr/callback
 */
@ConfigurationProperties(prefix = "sig.govbr")
public record GovBrProperties(
        boolean ativo,
        String clientId,
        String clientSecret,
        String urlAutorizacao,
        String urlToken,
        String urlAssinatura,
        String redirectUriModelo,
        String truststore,
        String truststoreSenha,
        Duration timeoutLeitura) {

    static final String MARCADOR_SUBDOMINIO = "{subdominio}";

    public GovBrProperties {
        clientId = nulo(clientId);
        clientSecret = nulo(clientSecret);
        urlAutorizacao = nulo(urlAutorizacao);
        urlToken = nulo(urlToken);
        urlAssinatura = nulo(urlAssinatura);
        redirectUriModelo = nulo(redirectUriModelo);
        truststore = nulo(truststore);
        truststoreSenha = nulo(truststoreSenha);
        timeoutLeitura = timeoutLeitura == null ? Duration.ofSeconds(10) : timeoutLeitura;

        if (!urlAutorizacao.isEmpty()) UrlSegura.exigirHttpsOuLocal("SIG_GOVBR_URL_AUTORIZACAO", urlAutorizacao);
        if (!urlToken.isEmpty()) UrlSegura.exigirHttpsOuLocal("SIG_GOVBR_URL_TOKEN", urlToken);
        if (!urlAssinatura.isEmpty()) UrlSegura.exigirHttpsOuLocal("SIG_GOVBR_URL_ASSINATURA", urlAssinatura);
        if (!redirectUriModelo.isEmpty()) {
            if (!redirectUriModelo.contains(MARCADOR_SUBDOMINIO)) {
                throw new IllegalStateException("SIG_GOVBR_REDIRECT_URI_MODELO precisa conter " + MARCADOR_SUBDOMINIO);
            }
            UrlSegura.exigirHttpsOuLocal("SIG_GOVBR_REDIRECT_URI_MODELO", redirectUriModelo.replace(MARCADOR_SUBDOMINIO, "exemplo"));
        }
    }

    /** OAuth pronto para uso: ativo e com todas as credenciais do integrador. */
    public boolean configurado() {
        return motivoNaoConfigurado().isEmpty();
    }

    /** Assinatura pronta: OAuth configurado, URL da API e cadeia ICP-Brasil. */
    public boolean assinaturaConfigurada() {
        return motivoAssinaturaNaoConfigurada().isEmpty();
    }

    public String motivoAssinaturaNaoConfigurada() {
        String motivo = motivoNaoConfigurado();
        if (!motivo.isEmpty()) return motivo;
        List<String> faltando = new ArrayList<>();
        if (urlAssinatura.isEmpty()) faltando.add("SIG_GOVBR_URL_ASSINATURA");
        if (!icpConfigurado()) faltando.add("SIG_GOVBR_TRUSTSTORE");
        return faltando.isEmpty() ? "" : "Assinatura Gov.br sem configuracao: faltam " + String.join(", ", faltando);
    }

    public boolean icpConfigurado() {
        return !truststore.isEmpty();
    }

    /** Texto para a tela e para o log dizendo exatamente o que falta. Vazio quando esta tudo configurado. */
    public String motivoNaoConfigurado() {
        if (!ativo) {
            return "Gov.br desativado (SIG_GOVBR_ATIVO=false) enquanto nao houver credenciais de integrador e homologacao";
        }
        List<String> faltando = new ArrayList<>();
        if (clientId.isEmpty()) faltando.add("SIG_GOVBR_CLIENT_ID");
        if (clientSecret.isEmpty()) faltando.add("SIG_GOVBR_CLIENT_SECRET");
        if (urlAutorizacao.isEmpty()) faltando.add("SIG_GOVBR_URL_AUTORIZACAO");
        if (urlToken.isEmpty()) faltando.add("SIG_GOVBR_URL_TOKEN");
        if (redirectUriModelo.isEmpty()) faltando.add("SIG_GOVBR_REDIRECT_URI_MODELO");
        return faltando.isEmpty() ? "" : "Gov.br sem configuracao: faltam " + String.join(", ", faltando);
    }

    /** Callback do municipio. Quem chama garante que o subdominio ja foi validado (DominioResolver). */
    public String redirectUri(String subdominio) {
        return redirectUriModelo.replace(MARCADOR_SUBDOMINIO, subdominio);
    }

    private static String nulo(String valor) {
        return valor == null ? "" : valor.trim();
    }
}
