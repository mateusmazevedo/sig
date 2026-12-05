package br.com.aetos.sig.fiscal;

import br.com.aetos.sig.relatorio.RelatoriosService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/**
 * Modulos fiscais (somente leitura). Publico: quem gere e quem fiscaliza o dinheiro. A competencia e opcional
 * ("2026-11"); sem ela vale a mais recente carregada. Dados financeiros do municipio: nunca em cache compartilhado.
 */
@RestController
@RequestMapping("/api/v1/fiscal")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('PREFEITO','SECRETARIO','FINANCEIRO','CONTROLE_INTERNO')")
public class FiscalController {

    private final FiscalService fiscal;
    private final RelatoriosService relatorios;

    /** Receita e caixa sao do municipio inteiro: usuario de secretaria (SECRETARIO) nao tem acesso. */
    @GetMapping("/arrecadacao")
    @PreAuthorize("hasAnyRole('PREFEITO','FINANCEIRO','CONTROLE_INTERNO')")
    public ResponseEntity<FiscalDto.Arrecadacao> arrecadacao(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia) {
        return privado(fiscal.arrecadacao(competencia));
    }

    /** Divida ativa agregada (tributo, faixa de atraso, bairro). Do municipio inteiro, como a arrecadacao. */
    @GetMapping("/divida-ativa")
    @PreAuthorize("hasAnyRole('PREFEITO','FINANCEIRO','CONTROLE_INTERNO')")
    public ResponseEntity<FiscalDto.DividaAtiva> dividaAtiva(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia) {
        return privado(fiscal.dividaAtiva(competencia));
    }

    @GetMapping("/execucao-orcamentaria")
    public ResponseEntity<FiscalDto.ExecucaoOrcamentaria> execucao(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia) {
        return privado(fiscal.execucao(competencia));
    }

    @GetMapping("/folha-de-pagamento")
    public ResponseEntity<FiscalDto.Folha> folha(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia) {
        return privado(fiscal.folha(competencia));
    }

    /** PDF da folha da competencia, por vinculo e por secretaria. Mesmos papeis e mesmo escopo de tenant da tela. */
    @GetMapping({"/folha-de-pagamento/exportar", "/folha/exportar"})
    public ResponseEntity<byte[]> exportarFolha(
            @RequestParam(required = false) @DateTimeFormat(pattern = "yyyy-MM") YearMonth competencia) {
        return relatorios.folha(competencia).comoDownload();
    }

    private static <T> ResponseEntity<T> privado(T corpo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(corpo);
    }
}
