package br.com.aetos.sig.executivo;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Simulador de cenarios: POST /cenario NAO altera dado nenhum (so le e calcula); POST /cenarios salva as premissas.
 * Dados financeiros do municipio inteiro: usuario de secretaria nao tem acesso.
 */
@RestController
@RequestMapping("/api/v1/simulador")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('PREFEITO','FINANCEIRO','CONTROLE_INTERNO')")
public class SimuladorController {

    private final SimuladorFiscalService service;

    @PostMapping("/cenario")
    public ResponseEntity<SimuladorDto.Resultado> simular(@Valid @RequestBody SimuladorDto.Premissas premissas) {
        return privado(service.simular(premissas));
    }

    @PostMapping("/cenarios")
    public ResponseEntity<SimuladorDto.CenarioSalvo> salvar(@Valid @RequestBody SimuladorDto.Salvar corpo) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(service.salvar(corpo.nome(), corpo.premissas()));
    }

    @GetMapping("/cenarios")
    public ResponseEntity<List<SimuladorDto.CenarioSalvo>> cenarios() {
        return privado(service.listar());
    }

    private static <T> ResponseEntity<T> privado(T corpo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(corpo);
    }
}
