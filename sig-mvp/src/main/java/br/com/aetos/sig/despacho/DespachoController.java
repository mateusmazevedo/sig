package br.com.aetos.sig.despacho;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Modo Despacho: a fila de decisoes do usuario logado, ja com o semaforo do Escudo de Risco.
 * Para decidir, a tela usa POST /api/v1/processos/{id}/tramitar (ENFILEIRAR ou DEVOLVER com motivo).
 */
@RestController
@RequestMapping("/api/v1/despachos")
@RequiredArgsConstructor
public class DespachoController {

    private static final String ACESSO =
            "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO','ADMIN_LOCAL','MASTER')";

    private final DespachoService service;

    /** limite: padrao 20, maximo 50. */
    @GetMapping("/fila")
    @PreAuthorize(ACESSO)
    public ResponseEntity<DespachoDto.Fila> fila(@RequestParam(required = false) Integer limite) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.fila(limite));
    }
}
