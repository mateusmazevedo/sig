package br.com.aetos.sig.executivo;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Mesma tabela do utils/lrf.test.ts do front: as duas pontas precisam concordar. */
class NivelLrfTest {

    private static final BigDecimal LIMITE = new BigDecimal("54");
    private static final BigDecimal ALERTA = new BigDecimal("90");
    private static final BigDecimal PRUDENCIAL = new BigDecimal("95");

    @Test
    void limiaresDerivadosDoLimite() {
        assertThat(NivelLrf.limiar(LIMITE, ALERTA)).isEqualByComparingTo("48.60");
        assertThat(NivelLrf.limiar(LIMITE, PRUDENCIAL)).isEqualByComparingTo("51.30");
    }

    @ParameterizedTest
    @CsvSource({
            "40.00, OK",
            "48.60, OK",          // exatamente 90% do limite ainda nao alerta
            "48.61, ALERTA",
            "51.30, ALERTA",
            "51.31, PRUDENCIAL",
            "54.00, PRUDENCIAL",  // no limite nao e excesso
            "54.01, EXCEDIDO",
            "60.00, EXCEDIDO"})
    void classificacao(String percentual, NivelLrf esperado) {
        assertThat(NivelLrf.classificar(new BigDecimal(percentual), LIMITE, ALERTA, PRUDENCIAL)).isEqualTo(esperado);
    }

    @Test
    void respeitaLimiteConfiguradoPorMunicipio() {
        assertThat(NivelLrf.classificar(new BigDecimal("50.50"), new BigDecimal("50"), ALERTA, PRUDENCIAL))
                .isEqualTo(NivelLrf.EXCEDIDO);
    }
}
