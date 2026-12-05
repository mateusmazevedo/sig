package br.com.aetos.sig.secretaria;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public final class SecretariaDto {

    private SecretariaDto() {}

    public record Criar(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,20}", message = "Código: até 20 letras, números, _ ou -") String codigo,
            @NotBlank @Size(max = 150) String nome) {}

    public record Item(UUID id, String codigo, String nome, boolean ativo) {
        static Item de(Secretaria s) {
            return new Item(s.getId(), s.getCodigo(), s.getNome(), s.isAtivo());
        }
    }
}
