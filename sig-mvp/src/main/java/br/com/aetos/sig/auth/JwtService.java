package br.com.aetos.sig.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Emite o JWT de acesso. Claims:
 *   sub = id do usuario · tenant_id · email · name · roles (lista de Papel) · fornecedor_cnpj (so terceirizada) · secretaria_id (so quem tem secretaria)
 *   iss · iat · exp · jti
 */
@Service
@RequiredArgsConstructor
public class JwtService {

    public record TokenEmitido(String valor, Instant expiraEm) {}

    private final JwtEncoder encoder;
    private final JwtProperties props;
    private final Clock clock;

    public TokenEmitido emitir(UsuarioToken usuario) {
        Instant agora = clock.instant();
        Instant expira = agora.plus(props.expiraEm());

        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(props.emissor())
                .subject(usuario.id().toString())
                .issuedAt(agora)
                .expiresAt(expira)
                .id(UUID.randomUUID().toString())
                .claim("tenant_id", usuario.tenantId().toString())
                .claim("email", usuario.email())
                .claim("name", usuario.nome())
                .claim("roles", usuario.papeis().stream().map(Enum::name).toList());
        if (usuario.fornecedorCnpj() != null) {
            claims.claim("fornecedor_cnpj", usuario.fornecedorCnpj());
        }
        if (usuario.secretariaId() != null) {
            claims.claim("secretaria_id", usuario.secretariaId().toString());
        }
        if (usuario.deveTrocarSenha()) {
            claims.claim("trocar_senha", true);
        }

        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
        return new TokenEmitido(token, expira);
    }
}
