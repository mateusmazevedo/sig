package br.com.aetos.sig.assinatura;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AssinaturaDto {

    private AssinaturaDto() {}

    /** Corpo de POST /lotes-assinatura. Ate 50 processos por lote. */
    public record CriarLote(
            @NotEmpty @Size(max = 50) List<@NotNull UUID> processoIds) {}

    /** Um item do lote: o processo na versao do documento que foi enfileirada. */
    public record Item(UUID processoId, String numero, int versaoDocumento, String hashDocumento,
                       String estado, String motivo) {}

    /** Resumo do lote para a tela. Itens ejetados aparecem como FALHA, com o motivo. */
    public record Resumo(UUID id, String estado, Instant criadoEm, Instant autorizadoEm, int totalItens,
                         List<Item> itens) {}
}
