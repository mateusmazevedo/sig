package br.com.aetos.sig.auth;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtException;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** O token que o login emite e o decoder que valida toda requisicao, sem Spring e sem Docker. */
class JwtServiceTest {

    private static final String SEGREDO = "segredo-de-teste-com-mais-de-32-bytes-ok!";
    private static final Instant AGORA = Instant.parse("2026-12-03T12:00:00Z");

    private final JwtConfig config = new JwtConfig();
    private final UUID usuarioId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    private JwtService servico(String segredo, String emissor, Duration validade, Instant agora) {
        JwtProperties props = new JwtProperties(segredo, emissor, validade);
        SecretKey chave = config.chaveJwt(props);
        JwtEncoder encoder = config.jwtEncoder(chave);
        return new JwtService(encoder, props, Clock.fixed(agora, ZoneOffset.UTC));
    }

    private JwtDecoder decoder(String segredo, String emissor) {
        JwtProperties props = new JwtProperties(segredo, emissor, Duration.ofHours(8));
        return config.jwtDecoder(config.chaveJwt(props), props);
    }

    private UsuarioToken usuario(String cnpj) {
        return new UsuarioToken(usuarioId, tenantId, "maria@rosario.gov.br", "Maria Souza",
                List.of(Papel.PREFEITO, Papel.FISCAL), cnpj, false);
    }

    @Test
    void senhaProvisoriaViraClaimTrocarSenha() {
        UsuarioToken provisoria = new UsuarioToken(usuarioId, tenantId, "a@b.gov.br", "A", List.of(Papel.PREFEITO), null, true);

        String token = servico(SEGREDO, "sig", Duration.ofHours(1), Instant.now()).emitir(provisoria).valor();

        assertThat(decoder(SEGREDO, "sig").decode(token).getClaimAsBoolean("trocar_senha")).isTrue();
    }

    @Test
    void tokenEmitidoEValidoEcarregaAsClaimsDoSig() {
        // validade longa o bastante para o decoder (que usa o relogio real) aceitar o token
        Instant agora = Instant.now();
        String token = servico(SEGREDO, "sig", Duration.ofHours(8), agora).emitir(usuario(null)).valor();

        Jwt jwt = decoder(SEGREDO, "sig").decode(token);

        assertThat(jwt.getSubject()).isEqualTo(usuarioId.toString());
        assertThat(jwt.getClaimAsString("tenant_id")).isEqualTo(tenantId.toString());
        assertThat(jwt.getClaimAsString("email")).isEqualTo("maria@rosario.gov.br");
        assertThat(jwt.getClaimAsString("name")).isEqualTo("Maria Souza");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly("PREFEITO", "FISCAL");
        assertThat(jwt.getClaims()).doesNotContainKey("fornecedor_cnpj").doesNotContainKey("trocar_senha");
        assertThat(jwt.getId()).isNotBlank();
    }

    @Test
    void usuarioDeTerceirizadaLevaOCnpjNoToken() {
        String token = servico(SEGREDO, "sig", Duration.ofHours(1), Instant.now())
                .emitir(usuario("11222333000181")).valor();

        assertThat(decoder(SEGREDO, "sig").decode(token).getClaimAsString("fornecedor_cnpj"))
                .isEqualTo("11222333000181");
    }

    @Test
    void tokenExpiradoERecusado() {
        // emitido ha 10 h com validade de 1 h: expirou ha 9 h (alem da tolerancia de relogio do decoder)
        String token = servico(SEGREDO, "sig", Duration.ofHours(1), Instant.now().minus(Duration.ofHours(10)))
                .emitir(usuario(null)).valor();

        assertThatThrownBy(() -> decoder(SEGREDO, "sig").decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenAssinadoComOutroSegredoERecusado() {
        String forjado = servico("outro-segredo-completamente-diferente-123456", "sig", Duration.ofHours(1), Instant.now())
                .emitir(usuario(null)).valor();

        assertThatThrownBy(() -> decoder(SEGREDO, "sig").decode(forjado)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenDeOutroEmissorERecusado() {
        String deOutro = servico(SEGREDO, "outro-sistema", Duration.ofHours(1), Instant.now())
                .emitir(usuario(null)).valor();

        assertThatThrownBy(() -> decoder(SEGREDO, "sig").decode(deOutro)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenAdulteradoERecusado() {
        String token = servico(SEGREDO, "sig", Duration.ofHours(1), Instant.now()).emitir(usuario(null)).valor();
        String[] partes = token.split("\\.");
        // troca o conteudo (payload) mantendo a assinatura original
        String payloadAdulterado = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"sub\":\"outro\",\"iss\":\"sig\",\"roles\":[\"PREFEITO\"]}".getBytes());
        String adulterado = partes[0] + "." + payloadAdulterado + "." + partes[2];

        assertThatThrownBy(() -> decoder(SEGREDO, "sig").decode(adulterado)).isInstanceOf(JwtException.class);
    }

    @Test
    void segredoCurtoImpedeASubida() {
        assertThatThrownBy(() -> config.chaveJwt(new JwtProperties("curto", "sig", Duration.ofHours(1))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }

    @Test
    void expiracaoSegueAConfiguracao() {
        var emitido = servico(SEGREDO, "sig", Duration.ofHours(8), AGORA).emitir(usuario(null));

        assertThat(emitido.expiraEm()).isEqualTo(AGORA.plus(Duration.ofHours(8)));
    }
}
