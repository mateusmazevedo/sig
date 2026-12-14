package br.com.aetos.sig.processo;

import java.time.Instant;
import java.util.UUID;

public final class AnexoDto {

    private AnexoDto() {}

    /** Metadados do anexo (o conteudo so sai pelo download). */
    public record Item(UUID id, UUID processoId, String nomeArquivo, String contentType, long tamanhoBytes,
                       String hashSha256, String enviadoPor, Instant criadoEm, boolean visualizavel) {}
}
