package br.com.aetos.sig.secretaria;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/secretarias")
@RequiredArgsConstructor
public class SecretariaController {

    private final SecretariaService service;

    /** Lista as secretarias; SECRETARIO e GESTOR_CONTRATO recebem so a propria. */
    @GetMapping
    @PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FINANCEIRO','CONTROLE_INTERNO','ADMIN_LOCAL','MASTER')")
    public List<SecretariaDto.Item> listar() {
        return service.listar();
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('PREFEITO','ADMIN_LOCAL','MASTER')")
    public ResponseEntity<SecretariaDto.Item> criar(@Valid @RequestBody SecretariaDto.Criar request) {
        return ResponseEntity.status(201).body(service.criar(request));
    }
}
