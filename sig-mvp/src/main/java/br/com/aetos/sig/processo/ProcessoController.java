package br.com.aetos.sig.processo;

import jakarta.validation.Valid;
import br.com.aetos.sig.relatorio.RelatoriosService;
import lombok.RequiredArgsConstructor;
import br.com.aetos.sig.shared.web.PaginaResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Motor de workflow (Pilar 3, Fase A).
 *
 *  - POST /{id}/tramitar: executa uma acao do fluxo. Papel da aresta conferido no service (403); transicao
 *    inexistente = 422 (service ou trigger); processo de outro municipio = 404.
 *  - GET /{id}/linha-do-tempo: o que ja aconteceu (cronologico) e onde o processo esta agora.
 */
@RestController
@RequestMapping("/api/v1/processos")
@RequiredArgsConstructor
public class ProcessoController {

    private static final String ACESSO =
            "hasAnyRole('PREFEITO','SECRETARIO','GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO','ADMIN_LOCAL','MASTER')";

    private final ProcessoService service;
    private final RelatoriosService relatorios;
    private final br.com.aetos.sig.relatorio.DossieTceService dossie;
    private final AnexoService anexos;

    /** Painel de processos: paginado, mais urgente primeiro (prazo mais proximo); filtros opcionais por tipo e status. */
    @GetMapping
    @PreAuthorize(ACESSO)
    public PaginaResponse<ProcessoDto.Resumo> listar(
            @RequestParam(required = false) String tipo,
            @RequestParam(required = false) String status,
            @PageableDefault(size = 20, sort = "prazoFinal") Pageable pageable) {
        return service.listar(tipo, status, pageable);
    }

    /** Mesas para onde este processo pode ser encaminhado (previstas no fluxo do tipo). */
    @GetMapping("/{id}/mesas-destino")
    @PreAuthorize(ACESSO)
    public ResponseEntity<java.util.List<String>> mesasDestino(@PathVariable UUID id) {
        return ResponseEntity.ok(service.mesasDestino(id));
    }

    /** Encaminha a outra mesa, sem mudar o status. Devolver = encaminhar de volta a mesa anterior. */
    @PostMapping("/{id}/encaminhar")
    @PreAuthorize(ACESSO)
    public ResponseEntity<ProcessoDto.Resumo> encaminhar(@PathVariable UUID id,
                                                         @Valid @RequestBody ProcessoDto.Encaminhar corpo) {
        return ResponseEntity.ok(ProcessoDto.Resumo.de(service.encaminhar(id, corpo.mesaDestino(), corpo.prazoDias(), corpo.motivo())));
    }

    @PostMapping("/{id}/tramitar")
    @PreAuthorize(ACESSO)
    public ResponseEntity<ProcessoDto.Resumo> tramitar(@PathVariable UUID id,
                                                       @Valid @RequestBody ProcessoDto.Tramitar corpo) {
        return ResponseEntity.ok(ProcessoDto.Resumo.de(service.tramitar(id, corpo.acao(), corpo.motivo())));
    }

    /** PDF do processo: situacao atual e historico de despachos. Mesmo publico da linha do tempo. */
    @GetMapping("/{id}/exportar")
    @PreAuthorize(ACESSO)
    public ResponseEntity<byte[]> exportar(@PathVariable UUID id) {
        return relatorios.processo(id).comoDownload();
    }

    /**
     * Dossie TCE: PDF cronologico (tramitacao, assinaturas, trilha de auditoria) com codigo de integridade.
     * A emissao fica registrada na trilha. Processo de outro municipio: 404.
     */
    @GetMapping("/{id}/dossie-tce")
    @PreAuthorize(ACESSO)
    public ResponseEntity<byte[]> dossieTce(@PathVariable UUID id) {
        return dossie.processo(id).comoDownload();
    }

    @GetMapping("/{id}/linha-do-tempo")
    @PreAuthorize(ACESSO)
    public ResponseEntity<ProcessoDto.LinhaDoTempo> linhaDoTempo(@PathVariable UUID id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())   // o tempo na mesa anda: nunca servir do cache
                .body(service.linhaDoTempo(id));
    }

    /** Anexos do processo (metadados; o conteudo sai pelo download). */
    @GetMapping("/{id}/anexos")
    @PreAuthorize(ACESSO)
    public ResponseEntity<java.util.List<AnexoDto.Item>> listarAnexos(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(anexos.listar(id));
    }

    /** Envia um anexo (multipart, campo "arquivo"). Entra na trilha de auditoria (ANEXO_ENVIADO). */
    @PostMapping(path = "/{id}/anexos", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(ACESSO)
    public ResponseEntity<AnexoDto.Item> enviarAnexo(@PathVariable UUID id,
                                                     @org.springframework.web.bind.annotation.RequestPart("arquivo") org.springframework.web.multipart.MultipartFile arquivo) {
        return ResponseEntity.status(org.springframework.http.HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(anexos.enviar(id, arquivo));
    }

    /**
     * Download do anexo. Com {@code inline=true} PDF e imagens abrem no navegador (Content-Disposition inline); qualquer
     * outro tipo sai sempre como anexo. nosniff + CSP sandbox: o conteudo enviado por usuario nunca executa script.
     */
    @GetMapping("/{id}/anexos/{idAnexo}/download")
    @PreAuthorize(ACESSO)
    public ResponseEntity<byte[]> baixarAnexo(@PathVariable UUID id, @PathVariable UUID idAnexo,
                                              @RequestParam(defaultValue = "false") boolean inline) {
        AnexoService.Arquivo a = anexos.baixar(id, idAnexo);
        var disp = (inline && a.visualizavel() ? org.springframework.http.ContentDisposition.inline() : org.springframework.http.ContentDisposition.attachment())
                .filename(a.nome(), java.nio.charset.StandardCharsets.UTF_8).build();
        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.parseMediaType(a.contentType()))
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION, disp.toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox")
                .cacheControl(CacheControl.noStore())
                .contentLength(a.conteudo().length)
                .body(a.conteudo());
    }

    /** Trilha de auditoria do processo, em ordem cronologica. Somente leitura; processo de outro municipio: 404. */
    @GetMapping("/{id}/auditoria")
    @PreAuthorize(ACESSO)
    public ResponseEntity<java.util.List<ProcessoDto.EventoAuditoria>> auditoria(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.trilha(id));
    }
}
