package br.com.aetos.sig.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Contratos da API de gestao de acessos. */
public final class UsuarioDto {

    private UsuarioDto() {}

    /** Celular so com digitos (DDD + numero). Nulo significa "sem celular" (a validacao ignora nulo). */
    public static final String REGEX_TELEFONE = "\\d{10,11}";
    private static final String MSG_TELEFONE = "Celular deve ter DDD e número, só com dígitos (10 ou 11)";

    public record Criar(
            @NotBlank @Size(max = 150) String nome,
            @NotBlank @Email @Size(max = 254) String email,
            @NotEmpty Set<Papel> perfis,
            @Pattern(regexp = "\\d{14}", message = "CNPJ deve ter 14 dígitos, sem pontuação") String fornecedorCnpj,
            @Pattern(regexp = REGEX_TELEFONE, message = MSG_TELEFONE) String telefoneWhatsapp,
            /** Secretaria do usuario (opcional). Define o escopo de SECRETARIO e GESTOR_CONTRATO. */
            UUID secretariaId) {}

    /** PUT /{id}/secretaria: troca a secretaria do usuario. Nulo remove o vinculo. */
    public record AlterarSecretaria(UUID secretariaId) {}

    public record AlterarStatus(@NotNull Boolean ativo) {}

    /** PUT /{id}/contato: substitui o celular do WhatsApp. Nulo remove o celular. */
    public record AlterarContato(@Pattern(regexp = REGEX_TELEFONE, message = MSG_TELEFONE) String telefoneWhatsapp) {}

    /**
     * SUBSTITUI os perfis do usuario pela lista enviada (nao e incremental). O CNPJ so e necessario ao
     * tornar a conta "terceirizada" (ou para trocar o da empresa); ao sair desse perfil ele e removido.
     */
    public record AlterarPerfis(
            @NotEmpty Set<Papel> perfis,
            @Pattern(regexp = "\\d{14}", message = "CNPJ deve ter 14 dígitos, sem pontuação") String fornecedorCnpj,
            /** Opcional: ao dar SECRETARIO ou GESTOR_CONTRATO a quem nao tem secretaria, informe-a aqui. */
            UUID secretariaId) {
        public AlterarPerfis(Set<Papel> perfis, String fornecedorCnpj) {
            this(perfis, fornecedorCnpj, null);
        }
    }

    public record AlterarSenha(
            @NotBlank @Size(max = 72) String senhaAtual,
            @NotBlank @Size(max = 72) String novaSenha) {}

    public record Item(
            UUID id, String nome, String email, boolean ativo, List<Papel> perfis, String fornecedorCnpj,
            Instant ultimoLoginEm, Instant bloqueadoAte, boolean deveTrocarSenha, Instant criadoEm,
            String telefoneWhatsapp, UUID secretariaId) {

        public static Item de(Usuario u) {
            return new Item(u.getId(), u.getNome(), u.getEmail(), u.isAtivo(), u.papeis(), u.getFornecedorCnpj(),
                    u.getUltimoLoginEm(), u.getBloqueadoAte(), u.isDeveTrocarSenha(), u.getCreatedAt(),
                    u.getTelefoneWhatsapp(), u.getSecretariaId());
        }
    }

    /** A senha provisoria so aparece nesta resposta; o servidor guarda apenas o hash. */
    public record Criado(Item usuario, String senhaTemporaria) {}

    public record SenhaTemporaria(String senhaTemporaria) {}

    public record PerfilOpcao(Papel codigo, String nome) {}
}
