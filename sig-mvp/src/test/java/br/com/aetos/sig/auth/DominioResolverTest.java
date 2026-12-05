package br.com.aetos.sig.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class DominioResolverTest {

    private static final String BASE = "sig.exemplo.gov.br";

    @Test
    void dominioInformadoTemPrioridadeESeNormaliza() {
        assertThat(DominioResolver.efetivo(" Rosario ", "saoluis." + BASE, BASE)).isEqualTo("rosario");
    }

    @Test
    void semInformadoUsaOSubdominioDoHostSobreODominioBase() {
        assertThat(DominioResolver.efetivo(null, "saoluis." + BASE, BASE)).isEqualTo("saoluis");
        assertThat(DominioResolver.efetivo("", "Rosario.SIG.Exemplo.gov.br", BASE)).isEqualTo("rosario");
    }

    @Test
    void hostForaDaBaseOuSemSubdominioNaoIdentificaMunicipio() {
        assertThat(DominioResolver.efetivo(null, "localhost", BASE)).isNull();
        assertThat(DominioResolver.efetivo(null, BASE, BASE)).isNull();                    // o proprio dominio base
        assertThat(DominioResolver.efetivo(null, "rosario.outro-site.com", BASE)).isNull();
        assertThat(DominioResolver.efetivo(null, "a.b." + BASE, BASE)).isNull();           // dois niveis
        assertThat(DominioResolver.efetivo(null, null, BASE)).isNull();
    }

    @Test
    void semDominioBaseConfiguradoOHostNuncaIdentificaMunicipio() {
        assertThat(DominioResolver.efetivo(null, "rosario.sig.exemplo.gov.br", "")).isNull();
        assertThat(DominioResolver.efetivo(null, "rosario.sig.exemplo.gov.br", null)).isNull();
    }

    @ParameterizedTest
    @CsvSource({"ros_ario", "-rosario", "rosario-", "ros ario", "ros.ario", "a'b", "'; DROP TABLE tenant;--"})
    void formatoInvalidoNaoPassa(String ruim) {
        assertThat(DominioResolver.valido(ruim)).isFalse();
        assertThat(DominioResolver.efetivo(ruim, "x." + BASE, BASE)).isNull();
    }
}
