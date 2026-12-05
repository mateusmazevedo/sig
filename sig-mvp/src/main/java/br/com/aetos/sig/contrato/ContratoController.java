package br.com.aetos.sig.contrato;

import br.com.aetos.sig.shared.web.PaginaResponse;
import jakarta.validation.Valid;
import br.com.aetos.sig.relatorio.RelatoriosService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/contratos")
@RequiredArgsConstructor
public class ContratoController {

    private static final String LEITURA =
            "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO')";
    private static final String GESTAO = "hasRole('GESTOR_CONTRATO')";

    private final ContratoService service;
    private final RelatoriosService relatorios;
    private final br.com.aetos.sig.relatorio.DossieTceService dossie;

    @PostMapping
    @PreAuthorize(GESTAO)
    public ResponseEntity<ContratoDto.Resposta> criar(@Valid @RequestBody ContratoDto.Criar request,
                                                      UriComponentsBuilder uri) {
        ContratoDto.Resposta criado = service.criar(request);
        return ResponseEntity
                .created(uri.path("/api/v1/contratos/{id}").buildAndExpand(criado.id()).toUri())
                .body(criado);
    }

    @GetMapping
    @PreAuthorize(LEITURA)
    public PaginaResponse<ContratoDto.Resposta> listar(
            @RequestParam(required = false) Contrato.Status status,
            @RequestParam(required = false) String secretaria,
            @PageableDefault(size = 20, sort = "vigenciaFimAtual") Pageable pageable) {
        return service.listar(status, secretaria, pageable);
    }

    /** PDF da relacao de contratos do municipio (filtros opcionais iguais aos da listagem). */
    @GetMapping("/exportar")
    @PreAuthorize(LEITURA)
    public ResponseEntity<byte[]> exportar(@RequestParam(required = false) Contrato.Status status,
                                           @RequestParam(required = false) String secretaria) {
        return relatorios.contratos(status, secretaria).comoDownload();
    }

    /** Dashboard do prefeito: contratos vigentes que vencem em ate 30, 60 e 90 dias. */
    @GetMapping("/alertas")
    @PreAuthorize(LEITURA)
    public ResponseEntity<ContratoDto.Alertas> alertas() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate()) // revalida sempre, via ETag (EtagConfig)
                .body(service.alertas());
    }

    /** Radar de contratos: vencimentos em 30/60/90 dias, aditivos perto do limite legal e contratos sem fiscal. */
    @GetMapping("/radar")
    @PreAuthorize(LEITURA)
    public ResponseEntity<ContratoDto.Radar> radar() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.radar());
    }

    /** Dossie TCE do contrato: ficha, aditivos, processos vinculados (tramitacao e assinaturas) e trilha de auditoria. */
    @GetMapping("/{id}/dossie-tce")
    @PreAuthorize(LEITURA)
    public ResponseEntity<byte[]> dossieTce(@PathVariable UUID id) {
        return dossie.contrato(id).comoDownload();
    }

    @GetMapping("/{id}")
    @PreAuthorize(LEITURA)
    public ContratoDto.Resposta buscar(@PathVariable UUID id) {
        return service.buscar(id);
    }

    @PostMapping("/{id}/aditivos")
    @PreAuthorize(GESTAO)
    public ResponseEntity<ContratoDto.AditivoResposta> registrarAditivo(
            @PathVariable UUID id, @Valid @RequestBody ContratoDto.AditivoCriar request,
            UriComponentsBuilder uri) {
        ContratoDto.AditivoResposta criado = service.registrarAditivo(id, request);
        return ResponseEntity
                .created(uri.path("/api/v1/contratos/{id}/aditivos").buildAndExpand(id).toUri())
                .body(criado);
    }

    @GetMapping("/{id}/aditivos")
    @PreAuthorize(LEITURA)
    public List<ContratoDto.AditivoResposta> listarAditivos(@PathVariable UUID id) {
        return service.listarAditivos(id);
    }
}
