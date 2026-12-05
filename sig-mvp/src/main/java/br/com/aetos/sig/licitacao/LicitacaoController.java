package br.com.aetos.sig.licitacao;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Ciclo de compras (Lei 14.133): painel de rastreamento e avanco de etapa. Nunca em cache compartilhado. */
@RestController
@RequestMapping("/api/v1/licitacoes")
@RequiredArgsConstructor
public class LicitacaoController {

    private static final String LEITURA = "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','CONTROLE_INTERNO','FINANCEIRO')";
    private static final String GESTAO = "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO')";

    private final LicitacaoService service;

    /** Licitacoes com a etapa de cada uma, tempo medio por etapa e gargalos ("Travado no Parecer Juridico"). */
    @GetMapping
    @PreAuthorize(LEITURA)
    public ResponseEntity<LicitacaoDto.Painel> painel() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.painel());
    }

    @PostMapping
    @PreAuthorize(GESTAO)
    public ResponseEntity<LicitacaoDto.Item> criar(@Valid @RequestBody LicitacaoDto.Criar corpo) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(service.criar(corpo));
    }

    @PostMapping("/{id}/avancar")
    @PreAuthorize(GESTAO)
    public ResponseEntity<LicitacaoDto.Item> avancar(@PathVariable UUID id, @Valid @RequestBody(required = false) LicitacaoDto.Avancar corpo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.avancar(id, corpo));
    }
}
