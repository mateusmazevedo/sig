package br.com.aetos.sig.processo;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Acompanhar, anotar e alertas de prazo. Mesmo corte de papeis da tela de processo. */
@RestController
@RequestMapping("/api/v1/processos")
public class ProcessoAcompanhamentoController {

    private static final String ACESSO =
            "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO','ADMIN_LOCAL','MASTER')";

    private final ProcessoAcompanhamentoService service;

    public ProcessoAcompanhamentoController(ProcessoAcompanhamentoService service) {
        this.service = service;
    }

    @PostMapping("/{id}/acompanhar")
    @PreAuthorize(ACESSO)
    public ResponseEntity<Map<String, Boolean>> ligar(@PathVariable UUID id) {
        service.acompanhar(id, true);
        return ResponseEntity.ok(Map.of("acompanhando", true));
    }

    @DeleteMapping("/{id}/acompanhar")
    @PreAuthorize(ACESSO)
    public ResponseEntity<Map<String, Boolean>> desligar(@PathVariable UUID id) {
        service.acompanhar(id, false);
        return ResponseEntity.ok(Map.of("acompanhando", false));
    }

    @GetMapping("/{id}/acompanhamento")
    @PreAuthorize(ACESSO)
    public ResponseEntity<Map<String, Boolean>> estado(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("acompanhando", service.estaAcompanhando(id)));
    }

    @GetMapping("/meus-acompanhados")
    @PreAuthorize(ACESSO)
    public ResponseEntity<List<ProcessoAcompanhamentoService.Acompanhado>> meus() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.meusAcompanhados());
    }

    @GetMapping("/{id}/anotacoes")
    @PreAuthorize(ACESSO)
    public ResponseEntity<List<ProcessoAcompanhamentoService.Anotacao>> anotacoes(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.anotacoes(id));
    }

    @PostMapping("/{id}/anotacoes")
    @PreAuthorize(ACESSO)
    public ResponseEntity<ProcessoAcompanhamentoService.Anotacao> anotar(@PathVariable UUID id, @RequestBody Map<String, String> corpo) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.anotar(id, corpo.get("texto")));
    }

    /** Alertas de prazo por mesa (vencidos e os que vencem em ate {@code dias}). */
    @GetMapping("/alertas-prazo")
    @PreAuthorize(ACESSO)
    public ResponseEntity<List<ProcessoAcompanhamentoService.GrupoAlerta>> alertas(@RequestParam(defaultValue = "3") int dias) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.alertasDePrazo(dias));
    }
}
