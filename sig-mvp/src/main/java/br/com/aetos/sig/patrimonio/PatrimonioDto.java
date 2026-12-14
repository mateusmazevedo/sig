package br.com.aetos.sig.patrimonio;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

public final class PatrimonioDto {

    private PatrimonioDto() {}

    public record CriarBem(
            @NotBlank @Size(max = 30) String tombamento,
            @NotBlank @Size(max = 200) String descricao,
            @Size(max = 60) String categoria,
            @NotNull @DecimalMin("0") @Digits(integer = 13, fraction = 2) BigDecimal valorAquisicao,
            @NotNull LocalDate dataAquisicao,
            @NotNull UUID secretariaId,
            @Size(max = 150) String localFisico) {}

    /** Origem nao vem do cliente: a transferencia sai da secretaria que e responsavel hoje. */
    public record Movimentar(
            @NotNull @Pattern(regexp = "TRANSFERENCIA|BAIXA") String tipo,
            UUID paraSecretariaId,
            @NotBlank @Size(min = 5, max = 300) String motivo) {}
}
