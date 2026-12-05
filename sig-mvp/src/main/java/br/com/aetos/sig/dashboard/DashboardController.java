package br.com.aetos.sig.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboard;

    /** Painel do prefeito: risco de paralisacao e volume de despachos do mes. A LRF real vem de /executivo/lrf. */
    @GetMapping("/resumo")
    @PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO')")
    public ResponseEntity<DashboardDto.Resumo> resumo() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate()) // revalida sempre, via ETag (EtagConfig)
                .body(dashboard.resumo());
    }
}
