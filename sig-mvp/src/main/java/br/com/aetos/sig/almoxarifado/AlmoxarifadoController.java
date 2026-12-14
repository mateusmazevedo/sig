package br.com.aetos.sig.almoxarifado;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/almoxarifado")
@RequiredArgsConstructor
public class AlmoxarifadoController {

    public static final String PODE_LER = "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FINANCEIRO','CONTROLE_INTERNO','ADMIN_LOCAL','MASTER')";
    static final String PODE_OPERAR = "hasAnyRole('FINANCEIRO','GESTOR_CONTRATO','ADMIN_LOCAL','MASTER')";

    private final AlmoxarifadoService servico;

    @GetMapping("/itens")
    @PreAuthorize(PODE_LER)
    public List<AlmoxarifadoService.ItemSaldo> itens(@RequestParam(required = false) String q) {
        return servico.itens(q, false);
    }

    @GetMapping("/itens/{id}")
    @PreAuthorize(PODE_LER)
    public AlmoxarifadoService.ItemSaldo item(@PathVariable UUID id) {
        return servico.item(id);
    }

    @GetMapping("/itens/{id}/movimentos")
    @PreAuthorize(PODE_LER)
    public List<AlmoxarifadoService.Movimento> movimentos(@PathVariable UUID id) {
        return servico.movimentos(id);
    }

    @GetMapping("/alertas")
    @PreAuthorize(PODE_LER)
    public List<AlmoxarifadoService.ItemSaldo> alertas() {
        return servico.alertas();
    }

    @PostMapping("/itens")
    @PreAuthorize(PODE_OPERAR)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, UUID> criarItem(@Valid @RequestBody AlmoxarifadoDto.CriarItem r) {
        return Map.of("id", servico.criarItem(r));
    }

    @PostMapping("/itens/{id}/movimentos")
    @PreAuthorize(PODE_OPERAR)
    @ResponseStatus(HttpStatus.CREATED)
    public AlmoxarifadoService.Movimento movimentar(@PathVariable UUID id, @Valid @RequestBody AlmoxarifadoDto.Movimentar r) {
        return servico.movimentar(id, r);
    }
}
