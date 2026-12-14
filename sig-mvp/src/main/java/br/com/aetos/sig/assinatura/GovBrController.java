package br.com.aetos.sig.assinatura;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Assinatura ICP-Brasil via Gov.br. O retorno do Gov.br cai numa ROTA DO APP (/govbr/callback), que ja tem a sessao
 * do gestor e entrega code + state aqui, autenticado: nada e publico, e quem consolida e o mesmo Prefeito que montou
 * o lote (ou o master).
 */
@RestController
@RequestMapping("/api/v1/assinatura/govbr")
public class GovBrController {

    private static final String QUEM_ASSINA = "hasAnyRole('PREFEITO','MASTER')";

    public record Iniciar(@NotNull UUID loteId) {}

    public record Consolidar(@NotBlank @Size(max = 2048) String code, @NotBlank @Size(max = 2048) String state) {}

    private final GovBrFluxoService fluxo;

    public GovBrController(GovBrFluxoService fluxo) {
        this.fluxo = fluxo;
    }

    /** O Gov.br esta pronto neste ambiente? (a tela escolhe entre o fluxo ICP e o lote local) */
    @GetMapping("/status")
    @PreAuthorize(QUEM_ASSINA)
    public ResponseEntity<Map<String, Boolean>> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("disponivel", fluxo.disponivel()));
    }

    /** Devolve a authorization_uri do Gov.br para o lote. Sem credenciais: 503 com o motivo. */
    @PostMapping("/autorizacao")
    @PreAuthorize(QUEM_ASSINA)
    public ResponseEntity<Map<String, String>> autorizacao(@Valid @RequestBody Iniciar corpo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("authorization_uri", fluxo.iniciar(corpo.loteId())));
    }

    /** Retorno do Gov.br: consolida o lote (autoriza, envia, valida o PKCS#7, marca ASSINADO, audita). */
    @PostMapping("/consolidar")
    @PreAuthorize(QUEM_ASSINA)
    public ResponseEntity<AssinaturaDto.Resumo> consolidar(@Valid @RequestBody Consolidar corpo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(fluxo.consolidar(corpo.code(), corpo.state()));
    }
}
