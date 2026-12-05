package br.com.aetos.sig.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService service;

    /** Dominio do SIG (ex.: sig.exemplo.gov.br). Vazio = so vale o "dominio" enviado no corpo. */
    @Value("${sig.dominio-base:}")
    private String dominioBase;

    /** Publica. Devolve o JWT de acesso; o municipio vem de "dominio" no corpo ou do subdominio do Host. */
    @PostMapping("/auth/login")
    public ResponseEntity<AuthDto.LoginResposta> login(@Valid @RequestBody AuthDto.LoginRequest request,
                                                       HttpServletRequest http) {
        String dominio = DominioResolver.efetivo(request.dominio(), http.getServerName(), dominioBase);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())   // token nunca fica em cache de navegador ou proxy
                .body(service.login(dominio, request.email(), request.senha()));
    }

    @GetMapping("/usuarios/me")
    public AuthDto.UsuarioResumo me(@AuthenticationPrincipal Jwt jwt) {
        return service.me(UUID.fromString(jwt.getSubject()));
    }
}
