package br.com.aetos.sig.shared.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Nome de quem esta operando (ator das trilhas de almoxarifado e patrimonio). */
public final class UsuarioAtual {

    private UsuarioAtual() {}

    public static String nome() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth instanceof AnonymousAuthenticationToken) {
            throw new AccessDeniedException("Acesso negado");
        }
        if (auth instanceof JwtAuthenticationToken jwt) {
            UsuarioAutenticado u = UsuarioAutenticado.from(jwt.getToken());
            if (u != null && u.username() != null) return u.username();
        }
        return auth.getName();
    }
}
