package br.com.aetos.sig.almoxarifado;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

public final class AlmoxarifadoDto {

    private AlmoxarifadoDto() {}

    public record CriarItem(
            @NotBlank @Size(max = 30) String codigo,
            @NotBlank @Size(max = 200) String descricao,
            @NotBlank @Size(max = 10) String unidade,
            @Size(max = 60) String categoria,
            @DecimalMin("0") @Digits(integer = 12, fraction = 3) BigDecimal estoqueMinimo) {}

    public record Movimentar(
            @NotNull @Pattern(regexp = "ENTRADA|SAIDA") String tipo,
            @NotNull @DecimalMin("0.001") @Digits(integer = 12, fraction = 3) BigDecimal quantidade,
            UUID secretariaId,
            @Size(max = 60) String documento,
            @Size(max = 300) String observacao) {}
}
