package br.com.aetos.sig.tenant;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1/tenant")
@RequiredArgsConstructor
public class TemaController {

    private final TemaService service;

    /**
     * Com ?dominio=rosario: PUBLICA (alimenta a tela de login com brasao e cores, antes de haver sessao);
     * so devolve nome e tema. Sem o parametro exige login e devolve o tema do municipio do token.
     * (A regra "publica so com dominio" esta no SecurityConfig.)
     */
    @GetMapping("/tema")
    public ResponseEntity<TemaDto.Resposta> tema(@RequestParam(required = false) String dominio) {
        if (dominio != null) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePublic())
                    .body(service.paraDominio(dominio));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate()) // revalida sempre, via ETag
                .body(service.doTenantAtual());
    }
}
