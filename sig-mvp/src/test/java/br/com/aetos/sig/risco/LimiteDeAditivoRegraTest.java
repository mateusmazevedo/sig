package br.com.aetos.sig.risco;

import br.com.aetos.sig.contrato.Contrato;
import br.com.aetos.sig.processo.Processo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Lei 14.133/2021, art. 125: teto de 25% sobre o valor inicial (o de cada contrato vem de limite_acrescimo_pct). */
class LimiteDeAditivoRegraTest {

    private final LimiteDeAditivoRegra regra = new LimiteDeAditivoRegra();

    /** Contrato de 10 milhoes, teto de 25% = 2,5 milhoes. */
    private static Contrato contrato(String acumulado) {
        Contrato c = new Contrato();
        c.setNumero("087");
        c.setAno((short) 2024);
        c.setValorInicial(new BigDecimal("10000000.00"));
        c.setLimiteAcrescimoPct(new BigDecimal("25.00"));
        c.setAcrescimoAcumulado(new BigDecimal(acumulado));
        return c;
    }

    private static Processo processo(String valor) {
        Processo p = new Processo();
        p.setValorEnvolvido(valor == null ? null : new BigDecimal(valor));
        return p;
    }

    private List<Achado> avaliar(Contrato c, Processo p) {
        return regra.avaliar(new ContextoDeRisco(p, c));
    }

    @Test
    void folgaDeSobraNaoApontaNada() {
        assertThat(avaliar(contrato("0"), processo("1000000.00"))).isEmpty();           // 40% do teto
        assertThat(avaliar(contrato("0"), processo("1999999.99"))).isEmpty();           // logo abaixo de 80%
    }

    @Test
    void aOitentaPorCentoDoTetoEAmarelo() {
        var achados = avaliar(contrato("0"), processo("2000000.00"));                   // exatamente 80%
        assertThat(achados).singleElement().satisfies(a -> {
            assertThat(a.nivel()).isEqualTo(NivelRisco.AMARELO);
            assertThat(a.regra()).isEqualTo(LimiteDeAditivoRegra.CODIGO);
            assertThat(a.fundamento()).contains("art. 125");
            assertThat(a.detalhe()).contains("20%").contains("25%").contains("087/2024");
        });
    }

    @Test
    void exatamenteNoTetoAindaEAmarelo() {
        assertThat(avaliar(contrato("0"), processo("2500000.00")))
                .singleElement().extracting(Achado::nivel).isEqualTo(NivelRisco.AMARELO);
    }

    @Test
    void passouDoTetoEVermelho() {
        assertThat(avaliar(contrato("0"), processo("2500000.01")))
                .singleElement().extracting(Achado::nivel).isEqualTo(NivelRisco.VERMELHO);
    }

    @Test
    void oAcrescimoJaAcumuladoEntraNaConta() {
        // 2,0 mi ja aprovados + 600 mil = 2,6 mi > teto de 2,5 mi
        assertThat(avaliar(contrato("2000000.00"), processo("600000.00")))
                .singleElement().extracting(Achado::nivel).isEqualTo(NivelRisco.VERMELHO);
    }

    @Test
    void tetoDeCinquentaPorCentoParaReformaVemDoProprioContrato() {
        Contrato c = contrato("0");
        c.setLimiteAcrescimoPct(new BigDecimal("50.00"));                               // teto = 5 mi
        assertThat(avaliar(c, processo("3000000.00"))).isEmpty();                       // 60% do teto
        assertThat(avaliar(c, processo("4000000.00")))
                .singleElement().extracting(Achado::nivel).isEqualTo(NivelRisco.AMARELO);
    }

    @Test
    void semContratoOuSemValorNaoHaOQueConferir() {
        assertThat(avaliar(null, processo("9999999.00"))).isEmpty();
        assertThat(avaliar(contrato("0"), processo(null))).isEmpty();
    }

    @Test
    void avaliacaoTomaOPiorNivel() {
        var amarelo = new Achado("A", NivelRisco.AMARELO, "t", "d", "f", java.util.Map.of());
        var vermelho = new Achado("B", NivelRisco.VERMELHO, "t", "d", "f", java.util.Map.of());
        assertThat(AvaliacaoDeRisco.de(List.of()).nivel()).isEqualTo(NivelRisco.VERDE);
        var av = AvaliacaoDeRisco.de(List.of(amarelo, vermelho));
        assertThat(av.nivel()).isEqualTo(NivelRisco.VERMELHO);
        assertThat(av.achados()).extracting(Achado::regra).containsExactly("B", "A");   // mais grave primeiro
    }
}
