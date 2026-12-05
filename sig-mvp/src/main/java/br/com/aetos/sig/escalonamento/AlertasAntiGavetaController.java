package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.escalonamento.AlertasAntiGavetaDto.Alertas;
import br.com.aetos.sig.escalonamento.AlertasAntiGavetaDto.Resumo;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/escalonamento")
@RequiredArgsConstructor
public class AlertasAntiGavetaController {

    private final AlertasAntiGavetaService alertas;

    /** Contagens do Anti-Gaveta, sem nomes de processo: o unico trecho do painel que o service worker guarda. */
    @GetMapping("/resumo")
    @PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO')")
    public ResponseEntity<Resumo> resumo() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate()) // revalida via ETag (EtagConfig)
                .body(alertas.resumo());
    }

    /** Cobrancas emitidas pelo Anti-Gaveta e a situacao de entrega de cada uma. Mesmo publico do painel do prefeito. */
    @GetMapping("/alertas")
    @PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO')")
    public ResponseEntity<Alertas> alertas() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate()) // painel de monitoramento: sempre revalida
                .body(alertas.listar());
    }
}
