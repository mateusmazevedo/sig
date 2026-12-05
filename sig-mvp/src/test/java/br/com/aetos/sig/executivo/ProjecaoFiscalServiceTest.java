package br.com.aetos.sig.executivo;

import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Cruzamento;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Minimo;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Pessoal;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Risco;
import br.com.aetos.sig.executivo.ProjecaoFiscalService.Ponto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A matematica do Termometro fiscal, sem banco: tendencia, cruzamento dos limiares e minimos constitucionais. */
class ProjecaoFiscalServiceTest {

    private static final BigDecimal LIMITE = new BigDecimal("54");
    private static final BigDecimal ALERTA = new BigDecimal("90");        // 48,6
    private static final BigDecimal PRUDENCIAL = new BigDecimal("95");    // 51,3
    private static final YearMonth NOV = YearMonth.of(2026, 11);

    /** Serie que termina em {@code fim} com {@code n} pontos, subindo {@code passo} por mes. */
    private static List<Ponto> serie(double fim, double passo, int n) {
        List<Ponto> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            l.add(new Ponto(NOV.minusMonths(n - 1 - i), BigDecimal.valueOf(fim - passo * (n - 1 - i))));
        }
        return l;
    }

    private static Pessoal avaliar(List<Ponto> s) {
        return ProjecaoFiscalService.avaliarPessoal(NOV.atDay(1), s, LIMITE, ALERTA, PRUDENCIAL);
    }

    // ------------------------------------------------------------------ tendencia

    @Test
    @DisplayName("tendencia: reta crescente de +0,5 p.p./mes devolve 0,500")
    void tendenciaLinear() {
        assertThat(ProjecaoFiscalService.tendenciaPorMes(serie(48, 0.5, 6))).isEqualByComparingTo("0.500");
    }

    @Test
    @DisplayName("tendencia: serie constante e zero; queda e negativa; um ponto so nao tem tendencia")
    void tendenciaConstanteQuedaEUmPonto() {
        assertThat(ProjecaoFiscalService.tendenciaPorMes(serie(48, 0, 5))).isEqualByComparingTo("0");
        assertThat(ProjecaoFiscalService.tendenciaPorMes(serie(48, -0.3, 5))).isEqualByComparingTo("-0.300");
        assertThat(ProjecaoFiscalService.tendenciaPorMes(serie(48, 0.5, 1))).isNull();
    }

    @Test
    @DisplayName("tendencia: meses sem apuracao entram pelo tempo real (nao pela posicao na lista)")
    void tendenciaToleraBuracos() {
        // 46,0 em set, 47,0 em nov (set->nov = 2 meses): +0,5 p.p. por mes
        List<Ponto> s = List.of(new Ponto(YearMonth.of(2026, 9), new BigDecimal("46.0")), new Ponto(NOV, new BigDecimal("47.0")));
        assertThat(ProjecaoFiscalService.tendenciaPorMes(s)).isEqualByComparingTo("0.500");
    }

    @Test
    @DisplayName("tendencia: ruido nao deturpa; a reta de minimos quadrados usa todos os pontos")
    void tendenciaComRuido() {
        double[] y = {47.0, 47.6, 47.9, 48.7, 48.9, 49.6};   // sobe ~0,52/mes com ruido
        List<Ponto> s = new ArrayList<>();
        for (int i = 0; i < y.length; i++) s.add(new Ponto(NOV.minusMonths(y.length - 1 - i), BigDecimal.valueOf(y[i])));
        assertThat(ProjecaoFiscalService.tendenciaPorMes(s).doubleValue()).isBetween(0.48, 0.56);
    }

    // ------------------------------------------------------------------ cruzamento

    @Test
    @DisplayName("cruzamento: 49,5% subindo 0,5/mes cruza o prudencial (51,3) em 4 meses e o legal (54) em 10")
    void cruzamentoCalculaOsMeses() {
        BigDecimal atual = new BigDecimal("49.50"), tend = new BigDecimal("0.500");
        Cruzamento prud = ProjecaoFiscalService.cruzamento(new BigDecimal("51.30"), atual, tend, NOV);
        Cruzamento legal = ProjecaoFiscalService.cruzamento(new BigDecimal("54"), atual, tend, NOV);
        assertThat(prud.meses()).isEqualTo(4);      // 49,5 + 0,5*4 = 51,5 > 51,3 (em 3 meses seria 51,0)
        assertThat(prud.previsto()).isEqualTo(LocalDate.of(2027, 3, 1));
        assertThat(legal.meses()).isEqualTo(10);    // 49,5 + 5 = 54,5 > 54 (em 9 meses seria 54,0, ainda nao excede)
    }

    @Test
    @DisplayName("cruzamento: exatamente no limiar ainda nao e rompimento (estrito, como o NivelLrf)")
    void cruzamentoEstrito() {
        Cruzamento c = ProjecaoFiscalService.cruzamento(new BigDecimal("54"), new BigDecimal("52.00"), new BigDecimal("1.000"), NOV);
        assertThat(c.meses()).isEqualTo(3);         // em 2 meses = 54,00 (nao excede); em 3 = 55
    }

    @Test
    @DisplayName("cruzamento: ja acima do limiar = 0 meses; tendencia estavel ou de queda = nao cruza; alem de 24 meses = nao cruza")
    void cruzamentoCasosLimite() {
        assertThat(ProjecaoFiscalService.cruzamento(new BigDecimal("51.30"), new BigDecimal("52"), new BigDecimal("-1"), NOV).meses()).isZero();
        assertThat(ProjecaoFiscalService.cruzamento(new BigDecimal("51.30"), new BigDecimal("48"), new BigDecimal("0.005"), NOV).meses()).isNull();
        assertThat(ProjecaoFiscalService.cruzamento(new BigDecimal("51.30"), new BigDecimal("48"), new BigDecimal("-0.4"), NOV).meses()).isNull();
        assertThat(ProjecaoFiscalService.cruzamento(new BigDecimal("51.30"), new BigDecimal("48"), null, NOV).meses()).isNull();
        // 3,3 p.p. a 0,1/mes = 33 meses: fora do horizonte
        assertThat(ProjecaoFiscalService.cruzamento(new BigDecimal("51.30"), new BigDecimal("48"), new BigDecimal("0.100"), NOV).meses()).isNull();
    }

    // ------------------------------------------------------------------ pessoal: risco e mensagem

    @Test
    @DisplayName("pessoal: 49,5% subindo 0,5/mes e CRITICO (prudencial em 4 meses) com a mensagem clara")
    void pessoalCriticoPorProjecao() {
        Pessoal p = avaliar(serie(49.5, 0.5, 6));
        assertThat(p.nivelAtual()).isEqualTo(NivelLrf.ALERTA);
        assertThat(p.prudencial().meses()).isEqualTo(4);
        assertThat(p.risco()).isEqualTo(Risco.CRITICO);
        assertThat(p.mensagem()).contains("Projeção de rompimento do limite prudencial (51,3%) em 4 meses")
                .contains("mar/2027").contains("+0,50 p.p. ao mês");
        assertThat(p.percentualEm6Meses()).isEqualByComparingTo("52.50");
    }

    @Test
    @DisplayName("pessoal: prudencial em 9 meses = ATENCAO; em 20 meses ou sem tendencia = SEGURO")
    void pessoalAtencaoESeguro() {
        assertThat(avaliar(serie(46.8, 0.5, 6)).risco()).isEqualTo(Risco.ATENCAO);      // 4,5/0,5 = 9 meses
        Pessoal seguro = avaliar(serie(44, 0.2, 6));                                     // 7,3/0,2 -> 37 meses
        assertThat(seguro.risco()).isEqualTo(Risco.SEGURO);
        assertThat(seguro.mensagem()).contains("Sem rompimento do limite prudencial projetado");
        assertThat(avaliar(serie(40, 0, 4)).risco()).isEqualTo(Risco.SEGURO);
    }

    @Test
    @DisplayName("pessoal: acima do prudencial e CRITICO e fala do limite legal; acima de 54% e excedido, com o art. 22")
    void pessoalPrudencialEExcedido() {
        Pessoal prud = avaliar(serie(52.0, 0.4, 6));
        assertThat(prud.nivelAtual()).isEqualTo(NivelLrf.PRUDENCIAL);
        assertThat(prud.risco()).isEqualTo(Risco.CRITICO);
        assertThat(prud.mensagem()).contains("Acima do limite prudencial").contains("limite legal de 54,0%");

        Pessoal exc = avaliar(serie(54.8, 0.1, 4));
        assertThat(exc.nivelAtual()).isEqualTo(NivelLrf.EXCEDIDO);
        assertThat(exc.legal().meses()).isZero();
        assertThat(exc.mensagem()).contains("excedido").contains("art. 22");
    }

    @Test
    @DisplayName("pessoal: com so um mes de apuracao nao ha tendencia e a mensagem diz isso")
    void pessoalSemTendencia() {
        Pessoal p = avaliar(serie(45, 0, 1));
        assertThat(p.tendenciaPpMes()).isNull();
        assertThat(p.risco()).isEqualTo(Risco.SEGURO);
        assertThat(p.mensagem()).contains("Faltam apurações");
    }

    // ------------------------------------------------------------------ minimos

    private static final LocalDate JUN = LocalDate.of(2026, 6, 1);

    @Test
    @DisplayName("minimo: faltam 4 p.p. sobre base de R$ 100 mi = R$ 4 mi; 6 meses restantes = R$ 666,7 mil por mes")
    void minimoAAplicar() {
        Minimo m = ProjecaoFiscalService.avaliarMinimo("Educação", "CF art. 212", new BigDecimal("25"), new BigDecimal("21"),
                JUN, new BigDecimal("100000000"));
        assertThat(m.faltaPp()).isEqualByComparingTo("4.00");
        assertThat(m.valorAAplicar()).isEqualByComparingTo("4000000.00");
        assertThat(m.mesesRestantes()).isEqualTo(6);
        assertThat(m.valorPorMes()).isEqualByComparingTo("666666.67");
        assertThat(m.situacao()).isEqualTo("A_CUMPRIR");
        assertThat(m.risco()).isEqualTo(Risco.ATENCAO);
        assertThat(m.mensagem()).contains("faltam R$ 4 mi").contains("até dez/2026").contains("6 meses restantes");
    }

    @Test
    @DisplayName("minimo: nos ultimos 3 meses do exercicio, faltar e CRITICO; em dezembro nao ha mais por mes")
    void minimoCriticoNoFimDoAno() {
        Minimo out = ProjecaoFiscalService.avaliarMinimo("Saúde", "LC 141", new BigDecimal("15"), new BigDecimal("14"),
                LocalDate.of(2026, 10, 1), new BigDecimal("200000000"));
        assertThat(out.risco()).isEqualTo(Risco.CRITICO);
        assertThat(out.valorAAplicar()).isEqualByComparingTo("2000000.00");
        assertThat(out.mesesRestantes()).isEqualTo(2);

        Minimo dez = ProjecaoFiscalService.avaliarMinimo("Saúde", "LC 141", new BigDecimal("15"), new BigDecimal("14"),
                LocalDate.of(2026, 12, 1), new BigDecimal("200000000"));
        assertThat(dez.valorPorMes()).isNull();
        assertThat(dez.risco()).isEqualTo(Risco.CRITICO);
        assertThat(dez.mensagem()).contains("último mês");
    }

    @Test
    @DisplayName("minimo: cumprido com folga e SEGURO; cumprido com menos de 1 p.p. de folga e MARGEM_CURTA (ATENCAO)")
    void minimoCumprido() {
        Minimo folga = ProjecaoFiscalService.avaliarMinimo("Educação", "CF", new BigDecimal("25"), new BigDecimal("27.4"), JUN, null);
        assertThat(folga.situacao()).isEqualTo("CUMPRIDO");
        assertThat(folga.risco()).isEqualTo(Risco.SEGURO);
        assertThat(folga.valorAAplicar()).isEqualByComparingTo("0");

        Minimo curta = ProjecaoFiscalService.avaliarMinimo("Saúde", "LC", new BigDecimal("15"), new BigDecimal("15.4"), JUN, null);
        assertThat(curta.situacao()).isEqualTo("MARGEM_CURTA");
        assertThat(curta.risco()).isEqualTo(Risco.ATENCAO);
        assertThat(curta.mensagem()).contains("folga de apenas");
    }

    @Test
    @DisplayName("minimo: sem base de receita a mensagem usa so os pontos percentuais, sem inventar reais")
    void minimoSemBase() {
        Minimo m = ProjecaoFiscalService.avaliarMinimo("Educação", "CF", new BigDecimal("25"), new BigDecimal("20"), JUN, null);
        assertThat(m.valorAAplicar()).isNull();
        assertThat(m.valorPorMes()).isNull();
        assertThat(m.mensagem()).contains("faltam 5,0% da base").doesNotContain("R$");
    }

    @Test
    @DisplayName("formatacao: R$ em mi, mil e inteiro")
    void formatacaoDeMoeda() {
        assertThat(ProjecaoFiscalService.moeda(new BigDecimal("4200000"))).isEqualTo("R$ 4,2 mi");
        assertThat(ProjecaoFiscalService.moeda(new BigDecimal("350000"))).isEqualTo("R$ 350 mil");
        assertThat(ProjecaoFiscalService.moeda(new BigDecimal("1250"))).isEqualTo("R$ 1.250");
    }
}
