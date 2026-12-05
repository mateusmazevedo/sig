package br.com.aetos.sig.shared.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Publica no TenantContext a claim "tenant_id" do JWT, que o BearerTokenAuthenticationFilter
 * ja validou. Registrado em SecurityConfig, logo apos esse filtro.
 *
 * NAO anotar com @Component: o Boot o registraria como filtro de servlet comum, antes do
 * Spring Security, quando ainda nao ha autenticacao.
 *
 * Token valido mas sem tenant_id (ou com valor que nao e UUID) recebe 403: o usuario esta
 * autenticado, so nao pode operar em nenhum municipio. Requisicoes sem token passam adiante
 * e sao barradas com 401 pela autorizacao.
 */
public class TenantFilter extends OncePerRequestFilter {

    static final String CLAIM = "tenant_id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();

        if (auth instanceof JwtAuthenticationToken jwt) {
            UUID tenantId = lerTenant(jwt.getToken().getClaimAsString(CLAIM));
            if (tenantId == null) {
                negar(response);   // fora do try: excecoes do restante da cadeia nao sao capturadas aqui
                return;
            }
            TenantContext.set(tenantId);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();   // a thread volta ao pool do servidor sem tenant
        }
    }

    private static UUID lerTenant(String claim) {
        if (claim == null || claim.isBlank()) return null;
        try {
            return UUID.fromString(claim);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static void negar(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("""
                {"status":403,"title":"Forbidden","codigo":"TENANT_AUSENTE",\
                "detail":"O token nao identifica um municipio (claim tenant_id ausente ou invalida)."}""");
    }
}
