package br.com.aetos.sig.relatorio;

import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** PDF pronto para download: o nome do arquivo e o conteudo. */
public record ArquivoPdf(String nome, byte[] conteudo) {

    /** Anexo (Content-Disposition) e nunca em cache: o relatorio traz dados do municipio. */
    public ResponseEntity<byte[]> comoDownload() {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(nome).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .contentLength(conteudo.length)
                .body(conteudo);
    }
}
