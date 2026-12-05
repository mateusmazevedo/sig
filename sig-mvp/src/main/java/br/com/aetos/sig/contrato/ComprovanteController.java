package br.com.aetos.sig.contrato;

import br.com.aetos.sig.contrato.ComprovanteTerceirizada.TipoComprovante;
import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import jakarta.validation.Valid;
import br.com.aetos.sig.relatorio.RelatoriosService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/** Competencia sempre no formato yyyy-MM (ex.: 2026-03). */
@RestController
@RequestMapping("/api/v1/comprovantes")
@RequiredArgsConstructor
public class ComprovanteController {

    private static final String GESTAO = "hasRole('GESTOR_CONTRATO')";
    private static final String ENVIO = "hasAnyRole('TERCEIRIZADA','GESTOR_CONTRATO')";
    private static final String ATESTO = "hasRole('FISCAL')";
    // FINANCEIRO entra so na leitura: ve os comprovantes para decidir a liquidacao, sem validar, rejeitar ou abrir
    private static final String CONSULTA = "hasAnyRole('GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO','FINANCEIRO','TERCEIRIZADA')";
    private static final String FINANCEIRO = "hasAnyRole('GESTOR_CONTRATO','FISCAL','CONTROLE_INTERNO','FINANCEIRO')";

    private final ComprovanteService service;
    private final RelatoriosService relatorios;

    /** Abre a competencia: cria as pendencias de GFIP, INSS e FGTS (idempotente). */
    @PostMapping("/competencias")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(GESTAO)
    public List<ComprovanteDto.Resposta> gerarPendencias(@Valid @RequestBody ComprovanteDto.GerarPendencias request,
                                                         @AuthenticationPrincipal Jwt jwt) {
        return service.gerarPendencias(request.contratoId(), request.competencia(), UsuarioAutenticado.from(jwt));
    }

    /** Envio ou reenvio de um documento (idempotente por contrato, competencia e tipo). */
    @PutMapping("/contratos/{contratoId}/competencias/{competencia}/{tipo}")
    @PreAuthorize(ENVIO)
    public ComprovanteDto.Resposta enviar(
            @PathVariable UUID contratoId,
            @PathVariable @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia,
            @PathVariable TipoComprovante tipo,
            @Valid @RequestBody ComprovanteDto.Enviar request,
            @AuthenticationPrincipal Jwt jwt) {
        return service.enviar(contratoId, competencia, tipo, request, UsuarioAutenticado.from(jwt));
    }

    @PostMapping("/{id}/validar")
    @PreAuthorize(ATESTO)
    public ComprovanteDto.Resposta validar(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.validar(id, UsuarioAutenticado.from(jwt));
    }

    @PostMapping("/{id}/rejeitar")
    @PreAuthorize(ATESTO)
    public ComprovanteDto.Resposta rejeitar(@PathVariable UUID id,
                                            @Valid @RequestBody ComprovanteDto.Rejeitar request,
                                            @AuthenticationPrincipal Jwt jwt) {
        return service.rejeitar(id, request.motivo(), UsuarioAutenticado.from(jwt));
    }

    @GetMapping
    @PreAuthorize(CONSULTA)
    public List<ComprovanteDto.Resposta> consultar(
            @RequestParam UUID contratoId,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia,
            @AuthenticationPrincipal Jwt jwt) {
        return service.consultar(contratoId, competencia, UsuarioAutenticado.from(jwt));
    }

    /** O financeiro pergunta: posso liquidar a nota desta competencia? */
    @GetMapping("/liberacao")
    @PreAuthorize(FINANCEIRO)
    public ComprovanteDto.Liberacao liberacao(
            @RequestParam UUID contratoId,
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia,
            @AuthenticationPrincipal Jwt jwt) {
        return service.liberacao(contratoId, competencia, UsuarioAutenticado.from(jwt));
    }

    /** PDF de um comprovante. Mesmos papeis da consulta; empresa terceirizada so baixa os do proprio CNPJ. */
    @GetMapping("/{id}/exportar")
    @PreAuthorize(CONSULTA)
    public ResponseEntity<byte[]> exportar(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return relatorios.comprovante(id, UsuarioAutenticado.from(jwt)).comoDownload();
    }
}
