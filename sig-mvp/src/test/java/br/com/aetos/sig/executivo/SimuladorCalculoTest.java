package br.com.aetos.sig.executivo;

import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Risco;
import br.com.aetos.sig.executivo.SimuladorCalculo.Base;
import br.com.aetos.sig.executivo.SimuladorCalculo.MinimoBase;
import br.com.aetos.sig.executivo.SimuladorDto.Premissas;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A matematica do simulador, so com numeros: RCL 100 mi, pessoal 50 mi (50%), limite 54%, alerta 90%, prudencial 95%. */
class SimuladorCalculoTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static Premissas prem(String reajuste, Integer novos, String salario, String queda, Integer meses, Integer horizonte) {
        return new Premissas(reajuste == null ? null : d(reajuste), novos, salario == null ? null : d(salario),
                queda == null ? null : d(queda), meses, horizonte);
    }

    private static Base base(BigDecimal caixaLivre, BigDecimal obrigacoes, BigDecimal baseAnual, List<MinimoBase> minimos) {
        return new Base(LocalDate.of(2026, 6, 1), d("100000000"), d("50000000"), d("54"), d("90"), d("95"),
                d("25"), d("8000000"), caixaLivre, obrigacoes, minimos, LocalDate.of(2026, 6, 1), baseAnual);
    }

    private static Base basePessoal() {
        return base(null, null, null, List.of());
    }

    @Test
    @DisplayName("sem premissas o cenario e igual a base (nenhum numero se mexe sozinho)")
    void semPremissas() {
        var p = SimuladorCalculo.pessoal(basePessoal(), Premissas.nenhuma());
        assertThat(p.percentualBase()).isEqualByComparingTo("50.00");
        assertThat(p.percentualCenario()).isEqualByComparingTo("50.00");
        assertThat(p.variacaoPp()).isEqualByComparingTo("0");
        assertThat(p.despesaCenario()).isEqualByComparingTo("50000000");
        assertThat(p.rclCenario()).isEqualByComparingTo("100000000");
        assertThat(p.nivelCenario()).as("50% ja passa de 48,6% (90% do limite)").isEqualTo(NivelLrf.ALERTA);
        assertThat(p.nivelBase()).isEqualTo(p.nivelCenario());
        assertThat(p.risco()).isEqualTo(Risco.ATENCAO);
        assertThat(p.folgaCenario()).as("54 mi de teto - 50 mi").isEqualByComparingTo("4000000");
    }

    @Test
    @DisplayName("reajuste de 5% no ano cheio: +2,5 mi de despesa, 52,5% da RCL = prudencial; so 6 meses pesa metade")
    void reajuste() {
        var cheio = SimuladorCalculo.pessoal(basePessoal(), prem("5", null, null, null, null, null));
        assertThat(cheio.impactoReajuste()).isEqualByComparingTo("2500000");
        assertThat(cheio.percentualCenario()).isEqualByComparingTo("52.50");
        assertThat(cheio.nivelCenario()).isEqualTo(NivelLrf.PRUDENCIAL);
        assertThat(cheio.risco()).isEqualTo(Risco.CRITICO);
        assertThat(cheio.folgaCenario()).isEqualByComparingTo("1500000");
        assertThat(cheio.mensagem()).contains("limite prudencial");

        var meio = SimuladorCalculo.pessoal(basePessoal(), prem("5", null, null, null, 6, null));
        assertThat(meio.impactoReajuste()).isEqualByComparingTo("1250000");
        assertThat(meio.percentualCenario()).isEqualByComparingTo("51.25");
        assertThat(meio.nivelCenario()).as("51,25 ainda nao passa de 51,3").isEqualTo(NivelLrf.ALERTA);
    }

    @Test
    @DisplayName("novos servidores custam salario x (1 + encargos) x meses: 100 x 3.000 x 1,25 x 12 = 4,5 mi")
    void novosServidores() {
        var p = SimuladorCalculo.pessoal(basePessoal(), prem(null, 100, "3000", null, null, null));
        assertThat(p.custoNovosServidores()).isEqualByComparingTo("4500000");
        assertThat(p.percentualCenario()).isEqualByComparingTo("54.50");
        assertThat(p.nivelCenario()).isEqualTo(NivelLrf.EXCEDIDO);
        assertThat(p.folgaCenario()).isEqualByComparingTo("-500000");
        assertThat(p.mensagem()).contains("estoura o limite legal").contains("excesso");
    }

    @Test
    @DisplayName("queda de 10% na arrecadacao encolhe a RCL: 50 / 90 = 55,56% — estoura sem gastar um real a mais")
    void quedaDeArrecadacao() {
        var p = SimuladorCalculo.pessoal(basePessoal(), prem(null, null, null, "10", null, null));
        assertThat(p.rclCenario()).isEqualByComparingTo("90000000");
        assertThat(p.despesaCenario()).isEqualByComparingTo("50000000");
        assertThat(p.percentualCenario()).isEqualByComparingTo("55.56");
        assertThat(p.nivelCenario()).isEqualTo(NivelLrf.EXCEDIDO);
        assertThat(p.variacaoPp()).isEqualByComparingTo("5.56");
    }

    @Test
    @DisplayName("exatamente no limite ainda nao e excesso (acima e estrito), como na LRF")
    void noLimite() {
        // 4 mi de reajuste sobre 50 mi = 8%: despesa 54 mi / RCL 100 mi = 54,00%
        var p = SimuladorCalculo.pessoal(basePessoal(), prem("8", null, null, null, null, null));
        assertThat(p.percentualCenario()).isEqualByComparingTo("54.00");
        assertThat(p.nivelCenario()).isEqualTo(NivelLrf.PRUDENCIAL);
        assertThat(p.folgaCenario()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("reajuste maximo que cabe: ate o prudencial (2,6%) e ate o legal (8%); 0 se nem sem reajuste cabe")
    void reajusteMaximo() {
        var p = SimuladorCalculo.pessoal(basePessoal(), Premissas.nenhuma());
        assertThat(p.reajusteMaximoPrudencialPct()).as("(51,3 mi - 50 mi) / 50 mi").isEqualByComparingTo("2.60");
        assertThat(p.reajusteMaximoLegalPct()).as("(54 mi - 50 mi) / 50 mi").isEqualByComparingTo("8.00");

        var comNovos = SimuladorCalculo.pessoal(basePessoal(), prem(null, 100, "3000", null, null, null));
        assertThat(comNovos.reajusteMaximoLegalPct()).as("as contratacoes ja estouraram").isEqualByComparingTo("0");

        var comQueda = SimuladorCalculo.pessoal(basePessoal(), prem(null, null, null, "10", null, null));
        assertThat(comQueda.reajusteMaximoLegalPct()).isEqualByComparingTo("0");
    }

    @Test
    @DisplayName("reajuste NEGATIVO (reducao) alivia o percentual")
    void reducao() {
        var p = SimuladorCalculo.pessoal(basePessoal(), prem("-10", null, null, null, null, null));
        assertThat(p.percentualCenario()).isEqualByComparingTo("45.00");
        assertThat(p.nivelCenario()).isEqualTo(NivelLrf.OK);
    }

    @Test
    @DisplayName("minimos: o valor aplicado fica e a base encolhe, entao o % sobe (limitado a 100); sem base, nada muda")
    void minimos() {
        var base = base(null, null, d("120000000"), List.of(
                new MinimoBase("Educação", "CF, art. 212", d("25"), d("22")),
                new MinimoBase("Saúde", "LC 141", d("15"), d("15.5"))));
        var r = SimuladorCalculo.minimos(base, prem(null, null, null, "10", null, null));

        assertThat(r.get(0).aplicadoDepoisPct()).as("22 x 120 / 108").isEqualByComparingTo("24.44");
        assertThat(r.get(0).depois().faltaPp()).isEqualByComparingTo("0.56");
        assertThat(r.get(0).depois().valorAAplicar()).as("108 mi x 0,56%").isEqualByComparingTo("604800");
        assertThat(r.get(1).aplicadoDepoisPct()).isEqualByComparingTo("17.22");
        assertThat(r.get(1).depois().situacao()).isEqualTo("CUMPRIDO");

        var semBase = SimuladorCalculo.minimos(base(null, null, null, List.of(new MinimoBase("Educação", "CF", d("25"), d("22")))),
                prem(null, null, null, "10", null, null));
        assertThat(semBase.get(0).aplicadoDepoisPct()).isEqualByComparingTo("22");
        assertThat(semBase.get(0).depois().valorAAplicar()).as("sem base em R$ nao inventa valor").isNull();
    }

    @Test
    @DisplayName("minimo cumprido com folga que a queda encolhe nao muda; sem queda o minimo e identico ao termometro")
    void minimosSemQueda() {
        var base = base(null, null, d("120000000"), List.of(new MinimoBase("Educação", "CF", d("25"), d("22"))));
        var r = SimuladorCalculo.minimos(base, Premissas.nenhuma()).get(0);
        assertThat(r.aplicadoDepoisPct()).isEqualByComparingTo("22");
        assertThat(r.piorou()).isFalse();
        assertThat(r.depois().valorAAplicar()).as("120 mi x 3%").isEqualByComparingTo("3600000");
    }

    @Test
    @DisplayName("caixa: disponibilidade 18 mi; perda 0,8 mi + reajuste 0,208 mi por mes: acaba no 18o mes")
    void caixa() {
        var base = base(d("30000000"), d("12000000"), null, List.of());
        var prem = prem("5", null, null, "10", null, 24);
        var cx = SimuladorCalculo.caixa(base, prem, SimuladorCalculo.pessoal(base, prem));

        assertThat(cx.disponibilidadeAtual()).isEqualByComparingTo("18000000");
        assertThat(cx.perdaReceitaMensal()).isEqualByComparingTo("800000");
        assertThat(cx.custoAdicionalMensal()).as("50 mi x 5% / 12").isEqualByComparingTo("208333.33");
        assertThat(cx.impactoMensal()).isEqualByComparingTo("1008333.33");
        assertThat(cx.serie()).hasSize(24);
        assertThat(cx.serie().get(0).cenario()).isEqualByComparingTo("16991666.67");
        assertThat(cx.serie().get(0).base()).isEqualByComparingTo("18000000");
        assertThat(cx.mesDeRuptura()).isEqualTo(18);
        assertThat(cx.risco()).isEqualTo(Risco.ATENCAO);
        assertThat(cx.mensagem()).contains("18º mês");
    }

    @Test
    @DisplayName("caixa: ruptura em ate 6 meses e critica; sem impacto fica seguro; sem caixa carregado nao ha bloco")
    void caixaRiscos() {
        var curto = base(d("5000000"), d("1000000"), null, List.of());
        var prem = prem(null, 100, "3000", null, null, 12);   // custo mensal 375 mil: 4 mi acabam no 11o mes
        assertThat(SimuladorCalculo.caixa(curto, prem, SimuladorCalculo.pessoal(curto, prem)).mesDeRuptura()).isEqualTo(11);

        var apertado = base(d("2000000"), d("1000000"), null, List.of());
        var rapido = SimuladorCalculo.caixa(apertado, prem, SimuladorCalculo.pessoal(apertado, prem));
        assertThat(rapido.mesDeRuptura()).isEqualTo(3);
        assertThat(rapido.risco()).isEqualTo(Risco.CRITICO);

        var nada = SimuladorCalculo.caixa(curto, Premissas.nenhuma(), SimuladorCalculo.pessoal(curto, Premissas.nenhuma()));
        assertThat(nada.risco()).isEqualTo(Risco.SEGURO);
        assertThat(nada.mesDeRuptura()).isNull();

        assertThat(SimuladorCalculo.caixa(basePessoal(), prem, SimuladorCalculo.pessoal(basePessoal(), prem))).isNull();
    }

    @Test
    @DisplayName("caixa livre que ja nao cobre as obrigacoes e critico antes de qualquer cenario")
    void caixaNegativoDeSaida() {
        var base = base(d("1000000"), d("3000000"), null, List.of());
        var cx = SimuladorCalculo.caixa(base, Premissas.nenhuma(), SimuladorCalculo.pessoal(base, Premissas.nenhuma()));
        assertThat(cx.disponibilidadeAtual()).isEqualByComparingTo("-2000000");
        assertThat(cx.risco()).isEqualTo(Risco.CRITICO);
        assertThat(cx.mesDeRuptura()).as("ja estava negativo: nao e ruptura causada pelo cenario").isNull();
    }

    @Test
    @DisplayName("veredito e o pior dos tres blocos; alertas listam so o que preocupa")
    void veredito() {
        var base = base(d("30000000"), d("12000000"), d("120000000"), List.of(new MinimoBase("Educação", "CF", d("25"), d("27"))));
        var tranquilo = Premissas.nenhuma();
        var p0 = SimuladorCalculo.pessoal(base, tranquilo);
        var m0 = SimuladorCalculo.minimos(base, tranquilo);
        var c0 = SimuladorCalculo.caixa(base, tranquilo, p0);
        assertThat(SimuladorCalculo.veredito(p0, m0, c0)).isEqualTo(Risco.ATENCAO);   // pessoal ja em alerta na base
        assertThat(SimuladorCalculo.alertas(p0, m0, c0)).hasSizeLessThanOrEqualTo(1);

        var ruim = prem(null, null, null, "10", null, null);
        var p1 = SimuladorCalculo.pessoal(base, ruim);
        assertThat(SimuladorCalculo.veredito(p1, SimuladorCalculo.minimos(base, ruim), SimuladorCalculo.caixa(base, ruim, p1))).isEqualTo(Risco.CRITICO);
        assertThat(SimuladorCalculo.alertas(p1, SimuladorCalculo.minimos(base, ruim), SimuladorCalculo.caixa(base, ruim, p1)))
                .anyMatch(a -> a.contains("estoura o limite legal"));
    }
}
