package br.com.aetos.sig.importacao;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ImportacaoDto {

    private ImportacaoDto() {}

    /** Uma linha que nao entrou, com o motivo (o numero e o da linha na planilha, cabecalho = 1). */
    public record Erro(int linha, String mensagem) {}

    /**
     * Resultado de uma carga. As linhas validas entram mesmo que outras tenham erro; carregar de novo a mesma
     * competencia substitui os valores (mesma secretaria/fonte), sem duplicar.
     */
    public record Resultado(UUID cargaId, ModuloCarga modulo, LocalDate competencia, int totalLinhas, int importadas,
                            int comErro, List<Erro> erros, boolean errosTruncados) {}

    public record Carga(UUID id, ModuloCarga modulo, LocalDate competencia, String secretaria, String arquivoNome,
                        int totalLinhas, int importadas, int comErro, String usuario, Instant criadoEm) {}
}
