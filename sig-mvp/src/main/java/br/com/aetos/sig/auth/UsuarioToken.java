package br.com.aetos.sig.auth;

import java.util.List;
import java.util.UUID;

/** O que entra no JWT: so dados leves e estaveis (nada de senha, hash ou estado de bloqueio). */
public record UsuarioToken(UUID id, UUID tenantId, String email, String nome, List<Papel> papeis,
                           String fornecedorCnpj, boolean deveTrocarSenha, UUID secretariaId) {

    public UsuarioToken(UUID id, UUID tenantId, String email, String nome, List<Papel> papeis,
                        String fornecedorCnpj, boolean deveTrocarSenha) {
        this(id, tenantId, email, nome, papeis, fornecedorCnpj, deveTrocarSenha, null);
    }

    public static UsuarioToken de(Usuario u) {
        return new UsuarioToken(u.getId(), u.getTenantId(), u.getEmail(), u.getNome(), u.papeis(),
                u.getFornecedorCnpj(), u.isDeveTrocarSenha(), u.getSecretariaId());
    }
}
