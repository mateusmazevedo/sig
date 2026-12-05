package br.com.aetos.sig.escalonamento;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Configuracao do webhook do n8n e descricao segura de erro de envio, sem Spring e sem Docker. */
class N8nRelayConfiguracaoTest {

    @Test
    void semUrlFicaEmEsperaSemErro() {
        N8nProperties p = new N8nProperties("", "", null, null);
        assertThat(p.configurado()).isFalse();
        assertThat(p.comToken()).isFalse();
        assertThat(p.timeoutConexao()).isEqualTo(Duration.ofSeconds(3));
        assertThat(p.timeoutLeitura()).isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void urlHttpsEAceita() {
        N8nProperties p = new N8nProperties("https://n8n.exemplo.gov.br/webhook/anti-gaveta", "tok", null, null);
        assertThat(p.configurado()).isTrue();
        assertThat(p.comToken()).isTrue();
    }

    @Test
    void httpSoEAceitoParaLocalhost() {
        assertThat(new N8nProperties("http://localhost:5678/webhook/x", "", null, null).configurado()).isTrue();
        assertThat(new N8nProperties("http://127.0.0.1:5678/webhook/x", "", null, null).configurado()).isTrue();
    }

    @Test
    void httpPublicoEhRecusadoSemRepetirAUrl() {
        assertThatThrownBy(() -> new N8nProperties("http://n8n.exemplo.gov.br/webhook?token=segredo", "", null, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SIG_N8N_WEBHOOK_URL")
                .hasMessageNotContaining("segredo")
                .hasMessageNotContaining("exemplo.gov.br");
    }

    @Test
    void erroHttpViraCodigoCurto() {
        RestClientException e = new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE, "indisponivel");
        assertThat(AntiGavetaRelay.descreverErro(e)).isEqualTo("HTTP_503");
    }

    @Test
    void timeoutOuRedeNaoVazaAUrl() {
        RestClientException e = new ResourceAccessException(
                "I/O error on POST request for \"https://n8n.exemplo.gov.br/webhook?token=segredo\"");
        String motivo = AntiGavetaRelay.descreverErro(e);
        assertThat(motivo).isEqualTo("TIMEOUT_OU_REDE");
        assertThat(motivo).doesNotContain("segredo").doesNotContain("http");
    }

    @Test
    void outrosErrosViramNomeDaClasseSemMensagem() {
        RestClientException e = new RestClientException("texto com https://segredo") {
            @Override
            public String getMessage() {
                return "texto com https://segredo";
            }
        };
        String motivo = AntiGavetaRelay.descreverErro(e);
        assertThat(motivo).startsWith("FALHA_ENVIO_");
        assertThat(motivo).doesNotContain("segredo");
    }
}
