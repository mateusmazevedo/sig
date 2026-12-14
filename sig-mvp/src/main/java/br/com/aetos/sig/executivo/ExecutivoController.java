package br.com.aetos.sig.executivo;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/executivo")
@RequiredArgsConstructor
public class ExecutivoController {

    private final LrfService lrf;
    private final ProjecaoFiscalService projecao;
    private final br.com.aetos.sig.relatorio.RelatoriosService relatorios;

    /** Velocimetro da LRF do Painel de Bolso. 404 (SEM apuracao) enquanto o municipio nao tiver dados. */
    @GetMapping("/lrf")
    @PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO','CONTROLE_INTERNO')")
    public ResponseEntity<LrfDto.Resumo> lrf() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate()) // revalida sempre, via ETag (EtagConfig)
                .body(lrf.resumo());
    }

    /** Historico mensal da LRF (ate 12 meses, mais antigo primeiro) para os sparklines dos indicadores. */
    @GetMapping("/lrf/historico")
    @PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO','CONTROLE_INTERNO')")
    public ResponseEntity<java.util.List<LrfDto.Ponto>> lrfHistorico(@org.springframework.web.bind.annotation.RequestParam(defaultValue = "12") int meses) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(lrf.historico(meses));
    }

    /**
     * Termometro fiscal: tendencia da LRF (quando cruza o prudencial e o legal) e quanto falta para os minimos de
     * ensino e saude. Sem apuracao/minimos carregados, o campo correspondente vem nulo/vazio (200, nao 404).
     */
    @GetMapping("/projecao-fiscal")
    @PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO','CONTROLE_INTERNO','FINANCEIRO')")
    public ResponseEntity<ProjecaoFiscalDto.Projecao> projecaoFiscal() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(projecao.projetar());
    }

    /** Briefing Executivo do Mes em PDF (riscos, radar de contratos, arrecadacao e execucao). Visao do municipio inteiro. */
    @GetMapping("/briefing/exportar")
    @PreAuthorize("hasAnyRole('PREFEITO','CONTROLE_INTERNO','FINANCEIRO')")
    public ResponseEntity<byte[]> briefing() {
        return relatorios.briefing().comoDownload();
    }
}
