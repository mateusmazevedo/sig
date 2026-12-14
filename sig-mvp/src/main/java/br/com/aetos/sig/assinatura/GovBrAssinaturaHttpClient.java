package br.com.aetos.sig.assinatura;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Envio do lote autorizado a API de assinatura do Gov.br.
 *
 * CONTRATO PROVISORIO: o formato do corpo ({referencia, itens[{referencia, hash, algoritmo}]}) e a resposta
 * ({idLote, itens[{referencia, pkcs7}]}) devem ser ajustados a documentacao do integrador quando as credenciais chegarem.
 * Sem configuracao completa (OAuth + URL + cadeia ICP), nenhuma chamada sai.
 */
@Component
public class GovBrAssinaturaHttpClient implements GovBrAssinaturaClient {

    private final GovBrProperties propriedades;
    private final RestClient http;

    public GovBrAssinaturaHttpClient(GovBrProperties propriedades) {
        this.propriedades = propriedades;
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(5_000);
        fabrica.setReadTimeout((int) propriedades.timeoutLeitura().toMillis());
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    @Override
    public ResultadoLote enviarLote(String subdominio, UUID loteId, List<ItemEnvio> itens, String accessToken) {
        if (!propriedades.assinaturaConfigurada()) {
            throw new GovBrNaoConfiguradoException(propriedades.motivoAssinaturaNaoConfigurada());
        }
        Map<String, Object> corpo = Map.of(
                "referencia", loteId.toString(),
                "itens", itens.stream()
                        .map(i -> Map.of("referencia", i.referencia(), "hash", i.hashDocumento(), "algoritmo", "SHA-256"))
                        .toList());
        RespostaLote resposta;
        try {
            resposta = http.post()
                    .uri(propriedades.urlAssinatura())
                    .headers(h -> h.setBearerAuth(accessToken))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(corpo)
                    .retrieve()
                    .body(RespostaLote.class);
        } catch (RestClientException e) {
            throw new GovBrFalhaException("O Gov.br nao aceitou o envio do lote (" + GovBrOAuthHttpClient.descreverFalha(e) + ")");
        }
        if (resposta == null || resposta.idLote() == null || resposta.idLote().isBlank()) {
            throw new GovBrFalhaException("Resposta do Gov.br sem identificador do lote");
        }
        List<ItemAssinado> assinados = new java.util.ArrayList<>();
        for (RespostaItem i : resposta.itens() == null ? List.<RespostaItem>of() : resposta.itens()) {
            if (i == null || i.referencia() == null || i.pkcs7() == null) continue;
            try {
                assinados.add(new ItemAssinado(i.referencia(), java.util.Base64.getDecoder().decode(i.pkcs7())));
            } catch (IllegalArgumentException e) {
                // pacote que nao e base64: o item fica sem pacote e vira FALHA na consolidacao
            }
        }
        return new ResultadoLote(resposta.idLote(), assinados);
    }

    /** pkcs7: DER do SignedData em base64. CONTRATO PROVISORIO, como o corpo do pedido. */
    record RespostaItem(@JsonProperty("referencia") String referencia, @JsonProperty("pkcs7") String pkcs7) {}

    record RespostaLote(@JsonProperty("idLote") String idLote, @JsonProperty("itens") List<RespostaItem> itens) {}
}
