package br.com.aetos.sig.licitacao;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class LicitacaoDto {

    private LicitacaoDto() {}

    public record Criar(
            @NotBlank @Size(max = 30) String numero,
            @NotBlank @Size(max = 300) String objeto,
            @NotBlank String modalidade,
            @NotNull @DecimalMin("0.00") BigDecimal valorEstimado,
            UUID secretariaId,
            UUID processoId) {}

    /** Corpo opcional de "avancar": so vale ao concluir (homologar). */
    public record Avancar(@DecimalMin("0.00") BigDecimal valorHomologado, UUID contratoId) {}

    /** Uma etapa do ciclo no painel: quantas compras estao nela, quantas travadas e quanto leva em media. */
    public record Etapa(String etapa, String rotulo, String descricao, int emAndamento, int travadas,
                        BigDecimal tempoMedioDias, int amostras, int limiteDias) {}

    public record Item(UUID id, String numero, String objeto, String modalidade, String etapa, String etapaRotulo,
                       String situacao, BigDecimal valorEstimado, BigDecimal valorHomologado, UUID secretariaId,
                       String secretariaNome, UUID processoId, UUID contratoId, Instant abertaEm,
                       Long diasNaEtapa, boolean travada, String mensagem) {}

    public record Resumo(int emAndamento, int concluidas, int travadas, BigDecimal valorEmAndamento,
                         BigDecimal cicloMedioDias) {}

    public record Painel(LocalDate referencia, Resumo resumo, List<Etapa> etapas, List<String> gargalos,
                         List<Item> itens, boolean truncado) {}
}
