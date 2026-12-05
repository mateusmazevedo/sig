package br.com.aetos.sig.assinatura;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Configuracao do Gov.br, estado OAuth e validador de cadeia, sem Spring e sem Docker. */
class GovBrConfiguracaoTest {

    private static final Instant AGORA = Instant.parse("2026-12-03T12:00:00Z");
    private static final String MODELO = "https://{subdominio}.sig.exemplo.gov.br/api/v1/assinatura/govbr/callback";

    private static GovBrProperties completo() {
        return new GovBrProperties(true, "cliente-teste", "segredo-teste-govbr", "https://sso.staging.acesso.gov.br/authorize",
                "https://sso.staging.acesso.gov.br/token", "https://assinatura.staging.gov.br/lotes", MODELO,
                "/etc/sig/icp.p12", "senha", Duration.ofSeconds(10));
    }

    private static GovBrProperties desligado() {
        return new GovBrProperties(false, "", "", "", "", "", "", "", "", null);
    }

    @Test
    void desligadoPorPadraoEDizQueFalta() {
        GovBrProperties p = desligado();
        assertThat(p.configurado()).isFalse();
        assertThat(p.motivoNaoConfigurado()).contains("SIG_GOVBR_ATIVO=false");
        assertThat(p.assinaturaConfigurada()).isFalse();
    }

    @Test
    void ativoMasSemCredenciaisListaCadaVariavelQueFalta() {
        GovBrProperties p = new GovBrProperties(true, "", "", "", "", "", "", "", "", null);
        assertThat(p.configurado()).isFalse();
        assertThat(p.motivoNaoConfigurado())
                .contains("SIG_GOVBR_CLIENT_ID", "SIG_GOVBR_CLIENT_SECRET", "SIG_GOVBR_URL_AUTORIZACAO",
                        "SIG_GOVBR_URL_TOKEN", "SIG_GOVBR_REDIRECT_URI_MODELO");
    }

    @Test
    void assinaturaExigeAlemDoOAuthAUrlDaApiECadeiaIcp() {
        GovBrProperties semIcp = new GovBrProperties(true, "c", "s", "https://a.gov.br/authorize",
                "https://a.gov.br/token", "https://a.gov.br/lotes", MODELO, "", "", null);
        assertThat(semIcp.configurado()).isTrue();
        assertThat(semIcp.motivoAssinaturaNaoConfigurada()).contains("SIG_GOVBR_TRUSTSTORE");
    }

    @Test
    void completoEstaConfigurado() {
        GovBrProperties p = completo();
        assertThat(p.configurado()).isTrue();
        assertThat(p.assinaturaConfigurada()).isTrue();
        assertThat(p.redirectUri("rosario")).isEqualTo("https://rosario.sig.exemplo.gov.br/api/v1/assinatura/govbr/callback");
    }

    @Test
    void redirectUriSemMarcadorDeSubdominioEhRecusadoNaSubida() {
        assertThatThrownBy(() -> new GovBrProperties(true, "c", "s", "", "", "", "https://sig.gov.br/callback", "", "", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("{subdominio}");
    }

    @Test
    void urlDeAutorizacaoEmHttpPublicoEhRecusada() {
        assertThatThrownBy(() -> new GovBrProperties(true, "c", "s", "http://sso.gov.br/authorize", "", "", "", "", "", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SIG_GOVBR_URL_AUTORIZACAO")
                .hasMessageNotContaining("sso.gov.br");
    }

    @Test
    void estadoIdaEVoltaRecuperaOSubdominio() {
        GovBrEstadoOAuth estado = new GovBrEstadoOAuth(completo(), Clock.fixed(AGORA, ZoneOffset.UTC));
        String valor = estado.gerar("rosario");
        assertThat(estado.validarEDevolverSubdominio(valor)).isEqualTo("rosario");
    }

    @Test
    void estadoAdulteradoEhRecusado() {
        GovBrEstadoOAuth estado = new GovBrEstadoOAuth(completo(), Clock.fixed(AGORA, ZoneOffset.UTC));
        String valor = estado.gerar("rosario");
        // troca o municipio no corpo sem refazer a assinatura
        String forjado = Base64ParaTeste.corpoComSubdominio("saoluis", valor) + valor.substring(valor.lastIndexOf('.'));
        assertThatThrownBy(() -> estado.validarEDevolverSubdominio(forjado)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void estadoDeOutroSegredoEhRecusado() {
        GovBrEstadoOAuth quem = new GovBrEstadoOAuth(completo(), Clock.fixed(AGORA, ZoneOffset.UTC));
        GovBrProperties outro = new GovBrProperties(true, "c", "outro-segredo", "https://a.gov.br/a",
                "https://a.gov.br/t", "", MODELO, "", "", null);
        GovBrEstadoOAuth atacante = new GovBrEstadoOAuth(outro, Clock.fixed(AGORA, ZoneOffset.UTC));
        String valor = atacante.gerar("rosario");
        assertThatThrownBy(() -> quem.validarEDevolverSubdominio(valor)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void estadoVencidoEhRecusado() {
        GovBrEstadoOAuth emitido = new GovBrEstadoOAuth(completo(), Clock.fixed(AGORA, ZoneOffset.UTC));
        String valor = emitido.gerar("rosario");
        GovBrEstadoOAuth depois = new GovBrEstadoOAuth(completo(), Clock.fixed(AGORA.plus(Duration.ofMinutes(11)), ZoneOffset.UTC));
        assertThatThrownBy(() -> depois.validarEDevolverSubdominio(valor))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("vencido");
    }

    @Test
    void estadoNuloOuLixoEhRecusado() {
        GovBrEstadoOAuth estado = new GovBrEstadoOAuth(completo(), Clock.fixed(AGORA, ZoneOffset.UTC));
        assertThatThrownBy(() -> estado.validarEDevolverSubdominio(null)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> estado.validarEDevolverSubdominio("sem-ponto")).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> estado.validarEDevolverSubdominio("%%%.###")).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void geracaoDeEstadoSemConfiguracaoAvisaOMotivo() {
        GovBrEstadoOAuth estado = new GovBrEstadoOAuth(desligado(), Clock.fixed(AGORA, ZoneOffset.UTC));
        assertThatThrownBy(() -> estado.gerar("rosario")).isInstanceOf(GovBrNaoConfiguradoException.class);
    }

    @Test
    void validadorSemTruststoreFalhaFechado() {
        ValidadorCadeiaIcpBrasil validador = new ValidadorCadeiaIcpBrasil(desligado());
        assertThatThrownBy(() -> validador.validar(new byte[] {1, 2, 3}, null))
                .isInstanceOf(GovBrNaoConfiguradoException.class)
                .hasMessageContaining("SIG_GOVBR_TRUSTSTORE");
    }

    @Test
    void validadorRecusaPacoteIlegivel() {
        GovBrProperties comIcp = new GovBrProperties(true, "c", "s", "https://a.gov.br/a", "https://a.gov.br/t", "",
                MODELO, "/nao/existe.p12", "senha", null);
        ValidadorCadeiaIcpBrasil validador = new ValidadorCadeiaIcpBrasil(comIcp);
        assertThatThrownBy(() -> validador.validar(new byte[] {0x00, 0x01, 0x02}, null))
                .isInstanceOf(br.com.aetos.sig.shared.error.RegraNegocioException.class);
    }

    /** Auxiliar: reescreve so a parte do corpo do estado, mantendo o formato base64url. */
    static final class Base64ParaTeste {
        private Base64ParaTeste() {}

        static String corpoComSubdominio(String novo, String estadoOriginal) {
            String corpo = estadoOriginal.substring(0, estadoOriginal.lastIndexOf('.'));
            String decodificado = new String(java.util.Base64.getUrlDecoder().decode(corpo), java.nio.charset.StandardCharsets.UTF_8);
            String trocado = novo + decodificado.substring(decodificado.indexOf('|'));
            return java.util.Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(trocado.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }
}
