package br.com.aetos.sig.secretaria;

import br.com.aetos.sig.shared.security.UsuarioAutenticado;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

/**
 * Resolve o {@link Escopo} do usuario logado a partir do JWT (papeis + claim secretaria_id).
 *
 * Regra: PREFEITO (e os administradores) enxergam o municipio inteiro. SECRETARIO e GESTOR_CONTRATO atuam so na
 * propria secretaria. Os demais papeis (FINANCEIRO, CONTROLE_INTERNO, FISCAL...) mantem a visao do municipio, como
 * antes. Chamadas sem usuario autenticado (jobs internos e testes de servico) nao sao restritas: o isolamento entre
 * municipios continua sendo do tenant (Hibernate + RLS), que vale sempre.
 */
@Component
public class EscopoSecretaria {

    /** Codigo que nunca existe: usuario de secretaria sem secretaria atribuida nao casa com nenhum registro. */
    static final String SEM_SECRETARIA = "\u0000sem-secretaria";

    private final SecretariaRepository secretarias;

    public EscopoSecretaria(SecretariaRepository secretarias) {
        this.secretarias = secretarias;
    }

    /**
     * Codigo da secretaria que limita o que o usuario ve (vazio = sem limite). Para quem e de secretaria mas nao tem
     * uma atribuida devolve um codigo que nao casa com nada, entao a consulta volta vazia (falha fechada).
     */
    public java.util.Optional<String> codigoRestrito() {
        Escopo e = atual();
        if (!e.restrito()) {
            return java.util.Optional.empty();
        }
        if (e.secretariaId() == null) {
            return java.util.Optional.of(SEM_SECRETARIA);
        }
        return java.util.Optional.of(secretarias.findById(e.secretariaId()).map(Secretaria::getCodigo).orElse(SEM_SECRETARIA));
    }

    private static final Set<String> SEM_RESTRICAO = Set.of("PREFEITO", "MASTER", "ADMIN_LOCAL");
    private static final Set<String> DE_SECRETARIA = Set.of("SECRETARIO", "GESTOR_CONTRATO");

    public Escopo atual() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Jwt jwt)) {
            return Escopo.MUNICIPIO;
        }
        return de(UsuarioAutenticado.papeisDe(jwt), jwt.getClaimAsString("secretaria_id"));
    }

    static Escopo de(Set<String> papeis, String secretariaClaim) {
        if (papeis.stream().anyMatch(SEM_RESTRICAO::contains)) {
            return Escopo.MUNICIPIO;
        }
        if (papeis.stream().noneMatch(DE_SECRETARIA::contains)) {
            return Escopo.MUNICIPIO;
        }
        return new Escopo(true, uuidOuNulo(secretariaClaim));
    }

    private static UUID uuidOuNulo(String valor) {
        try {
            return valor == null ? null : UUID.fromString(valor);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
