package br.com.aetos.sig.fiscal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A conta da divida ativa e da inadimplencia, sem banco: so numeros. */
class DividaAtivaCalculoTest {

    private static final LocalDate COMP = LocalDate.of(2026, 11, 1);

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static DividaAtiva linha(String tributo, String faixa, String bairro, int qtd, String saldo, String recuperado) {
        DividaAtiva l = new DividaAtiva();
        set(l, "tributo", tributo);
        set(l, "faixaAtraso", faixa);
        set(l, "bairro", bairro);
        set(l, "qtdInscricoes", qtd);
        set(l, "saldoAberto", d(saldo));
        set(l, "recuperado", d(recuperado));
        return l;
    }

    private static void set(Object alvo, String campo, Object valor) {
        try {
            var f = alvo.getClass().getDeclaredField(campo);
            f.setAccessible(true);
            f.set(alvo, valor);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("inadimplencia = (lancado - arrecadado) / lancado; sem lancamento nao existe; nunca negativa")
    void inadimplencia() {
        assertThat(DividaAtivaCalculo.inadimplencia(d("1000"), d("750"))).isEqualByComparingTo("25.0");
        assertThat(DividaAtivaCalculo.inadimplencia(d("3900000"), d("1940000"))).isEqualByComparingTo("50.3");
        assertThat(DividaAtivaCalculo.inadimplencia(d("1000"), d("1200"))).as("arrecadou mais que o lancado").isEqualByComparingTo("0");
        assertThat(DividaAtivaCalculo.inadimplencia(BigDecimal.ZERO, d("500"))).isNull();
        assertThat(DividaAtivaCalculo.inadimplencia(null, d("500"))).isNull();
    }

    @Test
    @DisplayName("taxa de recuperacao = recuperado / (saldo + recuperado); tudo zero da 0, sem dividir por zero")
    void recuperacao() {
        assertThat(DividaAtivaCalculo.taxaRecuperacao(d("900"), d("100"))).isEqualByComparingTo("10.0");
        assertThat(DividaAtivaCalculo.taxaRecuperacao(d("0"), d("100"))).isEqualByComparingTo("100.0");
        assertThat(DividaAtivaCalculo.taxaRecuperacao(d("500"), d("0"))).isEqualByComparingTo("0.0");
        assertThat(DividaAtivaCalculo.taxaRecuperacao(BigDecimal.ZERO, BigDecimal.ZERO)).isEqualByComparingTo("0.0");
    }

    @Test
    @DisplayName("agregar: totais, participacao por tributo/faixa/bairro e faixas na ordem de gravidade")
    void agregar() {
        var r = DividaAtivaCalculo.agregar(COMP, List.of(
                linha("IPTU", "ACIMA_365_DIAS", "Centro", 10, "600.00", "0"),
                linha("IPTU", "ATE_90_DIAS", "Centro", 5, "200.00", "50.00"),
                linha("ISS", "ATE_90_DIAS", "Vila Nova", 4, "200.00", "50.00")));

        assertThat(r.saldoAberto()).isEqualByComparingTo("1000.00");
        assertThat(r.recuperado()).isEqualByComparingTo("100.00");
        assertThat(r.inscricoes()).isEqualTo(19);
        assertThat(r.taxaRecuperacaoPct()).as("100 / 1100").isEqualByComparingTo("9.1");

        assertThat(r.porTributo()).extracting(FiscalDto.DividaFatia::chave).containsExactly("IPTU", "ISS");
        assertThat(r.porTributo().get(0).participacaoPct()).isEqualByComparingTo("80.0");
        assertThat(r.porTributo().get(0).saldoAberto()).isEqualByComparingTo("800.00");

        assertThat(r.porFaixa()).extracting(FiscalDto.DividaFatia::chave).containsExactly("ATE_90_DIAS", "ACIMA_365_DIAS");
        assertThat(r.acima365Pct()).isEqualByComparingTo("60.0");

        assertThat(r.porBairro()).extracting(FiscalDto.DividaFatia::chave).containsExactly("Centro", "Vila Nova");
        assertThat(r.porBairro().get(0).participacaoPct()).isEqualByComparingTo("80.0");
        assertThat(r.concentracaoTop3Pct()).isEqualByComparingTo("100.0");

        assertThat(r.matriz()).hasSize(3);
        assertThat(r.matriz().get(0).tributo()).isEqualTo("IPTU");
        assertThat(r.matriz().get(0).faixa()).as("faixa mais leve primeiro dentro do tributo").isEqualTo("ATE_90_DIAS");
    }

    @Test
    @DisplayName("bairros alem do limite viram 'Demais bairros'; a concentracao top 3 usa os tres maiores")
    void demaisBairros() {
        List<DividaAtiva> linhas = new ArrayList<>();
        for (int i = 1; i <= 11; i++) {   // bairro 1 = 11 mil, bairro 2 = 10 mil ... bairro 11 = 1 mil
            linhas.add(linha("IPTU", "ATE_90_DIAS", "Bairro " + String.format("%02d", i), 1, (12 - i) * 1000 + ".00", "0"));
        }
        var r = DividaAtivaCalculo.agregar(COMP, linhas);

        assertThat(r.porBairro()).hasSize(DividaAtivaCalculo.BAIRROS_EXIBIDOS + 1);
        var demais = r.porBairro().get(r.porBairro().size() - 1);
        assertThat(demais.chave()).isEqualTo(DividaAtivaCalculo.DEMAIS);
        assertThat(demais.saldoAberto()).as("bairros 9, 10 e 11: 3+2+1 mil").isEqualByComparingTo("6000.00");
        assertThat(r.saldoAberto()).isEqualByComparingTo("66000.00");
        assertThat(r.concentracaoTop3Pct()).as("(11+10+9) / 66").isEqualByComparingTo("45.5");
        var soma = r.porBairro().stream().map(FiscalDto.DividaFatia::saldoAberto).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(soma).as("agrupar nao perde nem cria dinheiro").isEqualByComparingTo(r.saldoAberto());
    }
}
