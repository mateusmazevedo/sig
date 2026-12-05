package br.com.aetos.sig.shared.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Quem esta chamando, extraido do JWT emitido pelo proprio SIG.
 *
 * @param id             claim sub (id do usuario); null se nao for um UUID
 * @param username       claim email (fallback: sub); identifica fiscal, gestor e autor de envios
 * @param papeis         claim roles (nomes de Papel, sem prefixo ROLE_)
 * @param fornecedorCnpj claim fornecedor_cnpj: so existe para usuarios de empresa terceirizada
 * @param secretariaId   claim secretaria_id: a secretaria do usuario (nulo = sem secretaria atribuida)
 */
public record UsuarioAutenticado(UUID id, String username, Set<String> papeis, String fornecedorCnpj,
                              UUID secretariaId) {

    public UsuarioAutenticado(UUID id, String username, Set<String> papeis, String fornecedorCnpj) {
        this(id, username, papeis, fornecedorCnpj, null);
    }

    public static final String TERCEIRIZADA = "TERCEIRIZADA";
    public static final String MASTER = "MASTER";

    public static UsuarioAutenticado from(Jwt jwt) {
        String email = jwt.getClaimAsString("email");
        return new UsuarioAutenticado(
                uuidOuNull(jwt.getSubject()),
                email != null ? email : jwt.getSubject(),
                papeisDe(jwt),
                jwt.getClaimAsString("fornecedor_cnpj"),
                uuidOuNull(jwt.getClaimAsString("secretaria_id")));
    }

    public static Set<String> papeisDe(Jwt jwt) {
        List<String> roles = jwt.getClaimAsStringList("roles");
        return roles == null ? Set.of() : roles.stream().collect(Collectors.toUnmodifiableSet());
    }

    public boolean temPapel(String papel) {
        return papeis.contains(papel);
    }

    private static UUID uuidOuNull(String valor) {
        try {
            return valor == null ? null : UUID.fromString(valor);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
