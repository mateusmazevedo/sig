package br.com.aetos.sig.busca;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Busca global. Fornecedores (CNPJ) nao entram: nao tem papel interno. Cada dominio filtra pelo proprio papel. */
@RestController
@RequestMapping("/api/v1/busca")
public class BuscaController {

    private static final String ACESSO = "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO','ADMIN_LOCAL','FINANCEIRO','MASTER')";

    private final BuscaService service;

    public BuscaController(BuscaService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize(ACESSO)
    public ResponseEntity<List<BuscaService.Resultado>> buscar(@RequestParam("q") String q) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.buscar(q));
    }
}
