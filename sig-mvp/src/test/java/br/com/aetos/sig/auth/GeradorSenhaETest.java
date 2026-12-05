package br.com.aetos.sig.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class GeradorSenhaETest {

    @Test
    void senhaProvisoriaTem14CaracteresSemAmbiguosEPassaNaPolitica() {
        for (int i = 0; i < 500; i++) {
            String senha = GeradorSenha.gerar();

            assertThat(senha).hasSize(14).doesNotContainPattern("[0O1lI]");
            assertThat(senha).containsPattern("[A-Z]").containsPattern("[a-z]").containsPattern("[0-9]");
            assertThat(PoliticaSenha.violacao(senha, "alguem@rosario.gov.br")).isEmpty();
        }
    }

    @Test
    void senhasNaoSeRepetem() {
        Set<String> geradas = new HashSet<>();
        for (int i = 0; i < 2000; i++) geradas.add(GeradorSenha.gerar());

        assertThat(geradas).hasSize(2000);
    }

    @ParameterizedTest
    @CsvSource({
            "curta1, maria@x.gov.br, 8 caracteres",
            "somenteletras, maria@x.gov.br, letras e números",
            "12345678, maria@x.gov.br, letras e números",
            "Maria1@X.gov.br, maria1@x.gov.br, igual ao e-mail"})
    void politicaRecusaSenhasFracas(String senha, String email, String trechoDoMotivo) {
        assertThat(PoliticaSenha.violacao(senha, email)).isPresent().get().asString().contains(trechoDoMotivo);
    }

    @Test
    void politicaAceitaSenhaBoaERecusaAcimaDe72Bytes() {
        assertThat(PoliticaSenha.violacao("Senha-forte-123", "x@y.gov.br")).isEmpty();
        assertThat(PoliticaSenha.violacao("a1".repeat(40), "x@y.gov.br")).isPresent();   // 80 bytes
        assertThat(PoliticaSenha.violacao(null, "x@y.gov.br")).isPresent();
    }
}
