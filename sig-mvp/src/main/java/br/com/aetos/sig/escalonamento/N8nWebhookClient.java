package br.com.aetos.sig.escalonamento;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Entrega HTTP de um evento ao webhook do n8n.
 *
 * - Timeouts de conexao e de leitura vem de {@link N8nProperties} (um webhook lento nao segura o lote).
 * - Idempotency-Key = chave_idempotencia do evento: se o commit do relay falhar depois do envio, o evento volta
 *   a ficar pendente e e reenviado com a MESMA chave; o n8n deve descartar a repeticao.
 * - Non-2xx e timeout viram {@link org.springframework.web.client.RestClientException}; quem chama decide o retry.
 */
@Component
public class N8nWebhookClient {

    static final String CABECALHO_IDEMPOTENCIA = "Idempotency-Key";

    private final N8nProperties propriedades;
    private final RestClient http;

    public N8nWebhookClient(N8nProperties propriedades) {
        this.propriedades = propriedades;
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout((int) propriedades.timeoutConexao().toMillis());
        fabrica.setReadTimeout((int) propriedades.timeoutLeitura().toMillis());
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    public boolean configurado() {
        return propriedades.configurado();
    }

    public void enviar(String chaveIdempotencia, String corpoJson) {
        RestClient.RequestBodySpec requisicao = http.post()
                .uri(propriedades.url())
                .contentType(MediaType.APPLICATION_JSON)
                .header(CABECALHO_IDEMPOTENCIA, chaveIdempotencia);
        if (propriedades.comToken()) {
            requisicao = requisicao.header(HttpHeaders.AUTHORIZATION, "Bearer " + propriedades.token());
        }
        requisicao.body(corpoJson).retrieve().toBodilessEntity();
    }
}
