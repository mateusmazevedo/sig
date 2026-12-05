package br.com.aetos.sig.auth;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * sig.jwt.secret: segredo HS256, minimo de 32 bytes, vindo de variavel de ambiente (SIG_JWT_SECRET).
 * Sem ele a aplicacao nao sobe: nao existe segredo padrao.
 */
@Validated
@ConfigurationProperties(prefix = "sig.jwt")
public record JwtProperties(
        @NotBlank String secret,
        @DefaultValue("sig") String emissor,
        @DefaultValue("PT4H") Duration expiraEm) {}
