package br.com.aetos.sig.auth;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class UsuarioTest {

    private static final Instant AGORA = Instant.parse("2026-12-03T12:00:00Z");

    @Test
    void emailEGuardadoEmMinusculasESemEspacos() {
        Usuario u = new Usuario();
        u.setEmail("  Maria.Souza@Rosario.GOV.br ");

        assertThat(u.getEmail()).isEqualTo("maria.souza@rosario.gov.br");
    }

    @Test
    void quintaFalhaSeguidaBloqueiaPor15Minutos() {
        Usuario u = new Usuario();
        for (int i = 0; i < Usuario.MAX_FALHAS - 1; i++) {
            u.registrarFalha(AGORA);
            assertThat(u.bloqueadoEm(AGORA)).isFalse();
        }

        u.registrarFalha(AGORA);

        assertThat(u.bloqueadoEm(AGORA)).isTrue();
        assertThat(u.getBloqueadoAte()).isEqualTo(AGORA.plus(Usuario.BLOQUEIO));
        assertThat(u.bloqueadoEm(AGORA.plus(Usuario.BLOQUEIO))).isFalse(); // passou o prazo
    }

    @Test
    void sucessoZeraAsFalhasELiberaAConta() {
        Usuario u = new Usuario();
        u.registrarFalha(AGORA);
        u.registrarFalha(AGORA);

        u.registrarSucesso(AGORA);

        assertThat(u.getTentativasFalhas()).isZero();
        assertThat(u.getBloqueadoAte()).isNull();
        assertThat(u.getUltimoLoginEm()).isEqualTo(AGORA);
    }

    @Test
    void depoisDoBloqueioOContadorRecomeca() {
        Usuario u = new Usuario();
        for (int i = 0; i < Usuario.MAX_FALHAS; i++) u.registrarFalha(AGORA);

        assertThat(u.getTentativasFalhas()).isZero();
    }
}
