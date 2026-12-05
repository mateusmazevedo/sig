package br.com.aetos.sig.assinatura;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Clock;
import java.time.Instant;

/**
 * OAuth do Gov.br por HTTP. Sem credenciais configuradas, nenhuma chamada sai: lanca
 * {@link GovBrNaoConfiguradoException} com o motivo exato.
 *
 * Erros do Gov.br viram {@link GovBrFalhaException} com um codigo curto (HTTP_400, INDISPONIVEL...). Nunca
 * repetimos o code, o client secret nem o token na mensagem.
 */
@Component
public class GovBrOAuthHttpClient implements GovBrOAuthClient {

    static final String ESCOPO = "openid govbr_confiabilidades";
    /** Quando o Gov.br nao informa a validade, assume 5 min: o token e usado logo depois do callback. */
    static final long VALIDADE_PADRAO_SEGUNDOS = 300;

    private final GovBrProperties propriedades;
    private final Clock clock;
    private final RestClient http;

    public GovBrOAuthHttpClient(GovBrProperties propriedades, Clock clock) {
        this.propriedades = propriedades;
        this.clock = clock;
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(5_000);
        fabrica.setReadTimeout((int) propriedades.timeoutLeitura().toMillis());
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    @Override
    public String urlAutorizacao(String subdominio, String estado) {
        exigirConfigurado();
        return UriComponentsBuilder.fromUriString(propriedades.urlAutorizacao())
                .queryParam("response_type", "code")
                .queryParam("client_id", propriedades.clientId())
                .queryParam("redirect_uri", propriedades.redirectUri(subdominio))
                .queryParam("scope", ESCOPO)
                .queryParam("state", estado)
                .encode()
                .build()
                .toUriString();
    }

    @Override
    public TokenGovBr trocarCodigo(String subdominio, String codigo) {
        exigirConfigurado();
        MultiValueMap<String, String> formulario = new LinkedMultiValueMap<>();
        formulario.add("grant_type", "authorization_code");
        formulario.add("code", codigo);
        formulario.add("redirect_uri", propriedades.redirectUri(subdominio));

        RespostaToken resposta;
        try {
            resposta = http.post()
                    .uri(propriedades.urlToken())
                    .headers(h -> h.setBasicAuth(propriedades.clientId(), propriedades.clientSecret()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(formulario)
                    .retrieve()
                    .body(RespostaToken.class);
        } catch (RestClientException e) {
            throw new GovBrFalhaException("O Gov.br nao aceitou a troca do codigo (" + descreverFalha(e) + ")");
        }
        if (resposta == null || resposta.accessToken() == null || resposta.accessToken().isBlank()) {
            throw new GovBrFalhaException("Resposta do Gov.br sem token de acesso");
        }
        long validade = resposta.expiresIn() > 0 ? resposta.expiresIn() : VALIDADE_PADRAO_SEGUNDOS;
        Instant expiraEm = clock.instant().plusSeconds(validade);
        return new TokenGovBr(resposta.accessToken(), expiraEm);
    }

    private void exigirConfigurado() {
        if (!propriedades.configurado()) {
            throw new GovBrNaoConfiguradoException(propriedades.motivoNaoConfigurado());
        }
    }

    static String descreverFalha(RestClientException e) {
        if (e instanceof HttpStatusCodeException http) {
            HttpStatusCode status = http.getStatusCode();
            return "HTTP_" + status.value();
        }
        return "INDISPONIVEL";
    }

    record RespostaToken(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") long expiresIn) {}
}
