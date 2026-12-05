package br.com.aetos.sig.assinatura;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Assinatura em lote (Pilar 3, Fase D). Criar e autorizar sao so do Prefeito (ou do master da plataforma).
 *
 * ATENCAO: POST /{id}/autorizar e um STAND-IN LOCAL. Com o Gov.br, a autorizacao chega pelo callback de
 * retorno do OAuth e chama o mesmo LoteAssinaturaService.autorizar; este endpoint deve ser removido ou
 * restrito a ambiente de desenvolvimento nessa fase.
 */
@RestController
@RequestMapping("/api/v1/lotes-assinatura")
@RequiredArgsConstructor
public class LoteAssinaturaController {

    private static final String LEITURA =
            "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO','ADMIN_LOCAL','MASTER')";

    private final LoteAssinaturaService service;

    @PostMapping
    @PreAuthorize("hasAnyRole('PREFEITO','MASTER')")
    public ResponseEntity<AssinaturaDto.Resumo> criar(@Valid @RequestBody AssinaturaDto.CriarLote corpo) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(service.criar(corpo.processoIds()));
    }

    @GetMapping("/{id}")
    @PreAuthorize(LEITURA)
    public ResponseEntity<AssinaturaDto.Resumo> consultar(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.consultar(id));
    }

    @PostMapping("/{id}/autorizar")
    @PreAuthorize("hasAnyRole('PREFEITO','MASTER')")
    public ResponseEntity<AssinaturaDto.Resumo> autorizar(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.autorizar(id));
    }
}
