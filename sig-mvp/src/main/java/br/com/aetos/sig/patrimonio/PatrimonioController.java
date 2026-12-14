package br.com.aetos.sig.patrimonio;

import br.com.aetos.sig.almoxarifado.AlmoxarifadoController;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/patrimonio")
@RequiredArgsConstructor
public class PatrimonioController {

    static final String PODE_OPERAR = "hasAnyRole('FINANCEIRO','ADMIN_LOCAL','MASTER')";

    private final PatrimonioService servico;

    @GetMapping("/bens")
    @PreAuthorize(AlmoxarifadoController.PODE_LER)
    public List<PatrimonioService.Bem> bens(@RequestParam(required = false) String q,
                                            @RequestParam(required = false) UUID secretariaId,
                                            @RequestParam(required = false) String situacao) {
        return servico.bens(q, secretariaId, situacao);
    }

    @GetMapping("/bens/{id}")
    @PreAuthorize(AlmoxarifadoController.PODE_LER)
    public PatrimonioService.Bem bem(@PathVariable UUID id) {
        return servico.bem(id);
    }

    @GetMapping("/bens/{id}/movimentos")
    @PreAuthorize(AlmoxarifadoController.PODE_LER)
    public List<PatrimonioService.Movimento> movimentos(@PathVariable UUID id) {
        return servico.movimentos(id);
    }

    @PostMapping("/bens")
    @PreAuthorize(PODE_OPERAR)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, UUID> criarBem(@Valid @RequestBody PatrimonioDto.CriarBem r) {
        return Map.of("id", servico.criarBem(r));
    }

    @PostMapping("/bens/{id}/movimentos")
    @PreAuthorize(PODE_OPERAR)
    @ResponseStatus(HttpStatus.CREATED)
    public PatrimonioService.Movimento movimentar(@PathVariable UUID id, @Valid @RequestBody PatrimonioDto.Movimentar r) {
        return servico.movimentar(id, r);
    }
}
