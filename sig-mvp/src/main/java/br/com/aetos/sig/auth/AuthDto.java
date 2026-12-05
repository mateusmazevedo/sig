package br.com.aetos.sig.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AuthDto {

    private AuthDto() {}

    /**
     * @param dominio subdominio do municipio (ex.: "rosario"). Opcional: sem ele vale o subdominio do Host.
     *                A senha tem teto de 72 caracteres porque o BCrypt ignora o que passa de 72 bytes.
     */
    public record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 72) String senha,
            @Pattern(regexp = DominioResolver.REGEX, message = "dominio invalido") String dominio) {

        /** Espacos nas bordas do e-mail sao removidos ANTES da validacao (o @Email recusa espaco). */
        public LoginRequest {
            if (email != null) email = email.trim();
        }
    }

    public record LoginResposta(String accessToken, String tokenType, Instant expiraEm, UsuarioResumo usuario) {}

    public record UsuarioResumo(UUID id, UUID tenantId, String nome, String email, List<Papel> perfis,
                                String fornecedorCnpj, boolean deveTrocarSenha) {

        public static UsuarioResumo de(UsuarioToken u) {
            return new UsuarioResumo(u.id(), u.tenantId(), u.nome(), u.email(), u.papeis(), u.fornecedorCnpj(),
                    u.deveTrocarSenha());
        }
    }
}
