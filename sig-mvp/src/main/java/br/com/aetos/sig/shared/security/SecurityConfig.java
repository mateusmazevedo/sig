package br.com.aetos.sig.shared.security;

import br.com.aetos.sig.shared.tenant.TenantFilter;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * API stateless protegida por JWT emitido pelo proprio SIG (ver auth/JwtConfig).
 *
 * Ordem na cadeia:  BearerTokenAuthenticationFilter (valida assinatura HS256, expiracao e emissor com o
 * JwtDecoder local)  ->  TenantFilter (le tenant_id do token ja validado)  ->  autorizacao por papel.
 * Nao ha mais provedor de identidade externo: o "filtro nativo de JWT" e esta cadeia, com o decoder
 * local no lugar do JWKS do Keycloak.
 *
 * Rotas publicas: POST /api/v1/auth/login e GET /api/v1/tenant/tema?dominio=... (tela de login).
 */
@Configuration
@EnableMethodSecurity
class SecurityConfig {

    @Bean
    SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)   // sem sessao nem cookie: nao ha CSRF a mitigar
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/tenant/tema").access(temaPublicoOuAutenticado())
                        // retorno do Gov.br: o navegador chega sem token; a protecao e o state assinado (GovBrEstadoOAuth)
                        .requestMatchers(HttpMethod.GET, "/api/v1/assinatura/govbr/callback").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth -> oauth
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())))
                .addFilterAfter(new TenantFilter(), BearerTokenAuthenticationFilter.class);
        return http.build();
    }

    /** O tema e publico so quando o chamador diz de qual municipio quer (?dominio=); sem isso exige login. */
    private static AuthorizationManager<RequestAuthorizationContext> temaPublicoOuAutenticado() {
        return (authentication, contexto) -> {
            boolean publico = contexto.getRequest().getParameter("dominio") != null;
            Authentication a = authentication.get();
            boolean autenticado = a != null && a.isAuthenticated() && !(a instanceof AnonymousAuthenticationToken);
            return new AuthorizationDecision(publico || autenticado);
        };
    }

    /** A claim roles do token vira ROLE_xxx; o nome do usuario (principal) e o e-mail. */
    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setPrincipalClaimName("email");
        converter.setJwtGrantedAuthoritiesConverter(jwt -> UsuarioAutenticado.papeisDe(jwt).stream()
                .map(papel -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + papel))
                .toList());
        return converter;
    }
}
