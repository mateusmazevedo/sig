package br.com.aetos.sig.folha;

import br.com.aetos.sig.shared.web.PaginaResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Folha por servidor. Acesso RESTRITO: so o Prefeito e o Controle Interno leem (e o master da plataforma). Cada
 * consulta e carga fica na trilha de auditoria. O CPF e sempre mascarado.
 */
@RestController
@RequestMapping("/api/v1/folha/servidores")
public class FolhaServidorController {

    static final String PODE_LER = "hasAnyRole('PREFEITO','CONTROLE_INTERNO','MASTER')";

    private final FolhaServidorService service;

    public FolhaServidorController(FolhaServidorService service) {
        this.service = service;
    }

    @GetMapping("/competencias")
    @PreAuthorize(PODE_LER)
    public ResponseEntity<List<YearMonth>> competencias() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.competencias());
    }

    @GetMapping
    @PreAuthorize(PODE_LER)
    public ResponseEntity<PaginaResponse<FolhaServidorService.ItemLista>> listar(
            @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia,
            @RequestParam(required = false) String secretaria,
            @RequestParam(defaultValue = "0") int pagina,
            @RequestParam(defaultValue = "50") int tamanho) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.listar(competencia, secretaria, pagina, tamanho));
    }

    @GetMapping("/{id}")
    @PreAuthorize(PODE_LER)
    public ResponseEntity<FolhaServidorService.Detalhe> detalhe(@PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.detalhe(id));
    }

    /** Carga da folha por servidor (planilha .xlsx ou .csv, formato longo: uma linha por rubrica). Substitui a competencia. */
    @PostMapping(path = "/carga", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(PODE_LER)
    public ResponseEntity<Map<String, Object>> carga(@RequestParam("arquivo") MultipartFile arquivo,
                                                     @RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia) {
        FolhaServidorService.Carga c = service.importar(arquivo, competencia);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(Map.of("competencia", c.competencia().toString(), "servidores", c.servidores(), "rubricas", c.rubricas()));
    }
}
