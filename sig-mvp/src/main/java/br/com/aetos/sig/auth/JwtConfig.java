package br.com.aetos.sig.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * JWT proprio do SIG: assinado e validado aqui mesmo (HS256), sem provedor de identidade externo.
 * O mesmo SecretKey assina no login e valida em toda requisicao.
 */
@Configuration
class JwtConfig {

    private static final int MINIMO_BYTES = 32; // 256 bits, o minimo do HS256

    @Bean
    SecretKey chaveJwt(JwtProperties props) {
        byte[] bytes = props.secret().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MINIMO_BYTES) {
            throw new IllegalStateException("sig.jwt.secret precisa ter ao menos " + MINIMO_BYTES + " bytes");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey chave) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(chave));
    }

    /** Valida assinatura, expiracao e emissor. Esta e a "validacao do token" de toda a API. */
    @Bean
    JwtDecoder jwtDecoder(SecretKey chave, JwtProperties props) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(chave).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(props.emissor()));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder(@Value("${sig.seguranca.bcrypt-strength:12}") int forca) {
        return new BCryptPasswordEncoder(forca);
    }
}
