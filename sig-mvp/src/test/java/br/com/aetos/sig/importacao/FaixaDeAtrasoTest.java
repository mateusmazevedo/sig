package br.com.aetos.sig.importacao;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FaixaDeAtrasoTest {

    @Test
    @DisplayName("aceita o codigo e o texto livre da planilha, com ou sem acento e maiusculas")
    void aceita() {
        for (String v : new String[] {"ATE_90_DIAS", "até 90 dias", "Ate 90", "0 a 90 dias", "90 dias"}) {
            assertThat(ImportacaoPlanilhaService.faixaDeAtraso(v)).as(v).isEqualTo("ATE_90_DIAS");
        }
        for (String v : new String[] {"91_A_180_DIAS", "91 a 180", "91-180 dias"}) {
            assertThat(ImportacaoPlanilhaService.faixaDeAtraso(v)).as(v).isEqualTo("91_A_180_DIAS");
        }
        for (String v : new String[] {"181_A_365_DIAS", "181 a 365 dias", "181-365"}) {
            assertThat(ImportacaoPlanilhaService.faixaDeAtraso(v)).as(v).isEqualTo("181_A_365_DIAS");
        }
        for (String v : new String[] {"ACIMA_365_DIAS", "acima de 365 dias", "Mais de 365", "365+"}) {
            assertThat(ImportacaoPlanilhaService.faixaDeAtraso(v)).as(v).isEqualTo("ACIMA_365_DIAS");
        }
    }

    @Test
    @DisplayName("faixa desconhecida vira erro da linha, nunca um chute")
    void recusa() {
        for (String v : new String[] {"", "30 dias", "91 a 200", "varias"}) {
            assertThatThrownBy(() -> ImportacaoPlanilhaService.faixaDeAtraso(v)).as(v)
                    .hasMessageContaining("Faixa de atraso inválida");
        }
    }
}
