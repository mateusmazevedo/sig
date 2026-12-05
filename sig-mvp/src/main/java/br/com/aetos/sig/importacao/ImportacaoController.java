package br.com.aetos.sig.importacao;

import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.YearMonth;
import java.util.List;

/**
 * Carga de planilhas dos modulos fiscais. O municipio e a secretaria vem sempre do token do usuario, nunca da
 * planilha nem de parametro. PREFEITO e FINANCEIRO carregam qualquer secretaria (a planilha diz qual);
 * SECRETARIO so a propria (e nao carrega arrecadacao, que e do municipio).
 */
@RestController
@RequestMapping("/api/v1/importacao")
@RequiredArgsConstructor
public class ImportacaoController {

    private static final String PODE_IMPORTAR = "hasAnyRole('PREFEITO','FINANCEIRO','SECRETARIO')";

    private final ImportacaoPlanilhaService service;

    @PostMapping(path = "/carga", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(PODE_IMPORTAR)
    public ImportacaoDto.Resultado carga(@RequestParam("arquivo") MultipartFile arquivo,
                                         @RequestParam("modulo") ModuloCarga modulo,
                                         @RequestParam("competencia") @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia,
                                         @AuthenticationPrincipal Jwt jwt) {
        return service.importar(arquivo, modulo, competencia, UsuarioAutenticado.from(jwt));
    }

    /** Historico das ultimas cargas (quem enviou, quando, quantas linhas entraram). */
    @GetMapping("/cargas")
    @PreAuthorize(PODE_IMPORTAR)
    public ResponseEntity<List<ImportacaoDto.Carga>> cargas() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.ultimas());
    }
}
