package br.com.aetos.sig.assinatura;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Retorno do Gov.br ao municipio: o navegador do signatario volta com ?code&state.
 *
 * PUBLICO por necessidade (o navegador chega sem token). A protecao e o state assinado: sem um state valido e
 * vencido, nada e trocado. O subdominio vem do state, nunca do pedido, e escolhe o redirect_uri.
 *
 * Nesta fase o code e trocado por token e a troca e confirmada, mas o token NAO e guardado: o vinculo do
 * signatario e o token entram na proxima etapa, junto com a assinatura.
 */
@RestController
@RequestMapping("/api/v1/assinatura/govbr")
public class GovBrCallbackController {

    private final GovBrProperties propriedades;
    private final GovBrEstadoOAuth estado;
    private final GovBrOAuthClient oauth;

    public GovBrCallbackController(GovBrProperties propriedades, GovBrEstadoOAuth estado, GovBrOAuthClient oauth) {
        this.propriedades = propriedades;
        this.estado = estado;
        this.oauth = oauth;
    }

    @GetMapping("/callback")
    public ResponseEntity<Map<String, String>> callback(@RequestParam("code") String code,
                                                        @RequestParam("state") String state) {
        if (!propriedades.configurado()) {
            throw new GovBrNaoConfiguradoException(propriedades.motivoNaoConfigurado());
        }
        String subdominio = estado.validarEDevolverSubdominio(state);
        oauth.trocarCodigo(subdominio, code);
        return ResponseEntity.accepted().body(Map.of("situacao", "CODIGO_TROCADO"));
    }
}
