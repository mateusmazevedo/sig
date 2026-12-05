package br.com.aetos.sig.executivo;

import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Minimo;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Risco;
import br.com.aetos.sig.executivo.SimuladorDto.Caixa;
import br.com.aetos.sig.executivo.SimuladorDto.MinimoSimulado;
import br.com.aetos.sig.executivo.SimuladorDto.Pessoal;
import br.com.aetos.sig.executivo.SimuladorDto.PontoCaixa;
import br.com.aetos.sig.executivo.SimuladorDto.Premissas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static br.com.aetos.sig.executivo.ProjecaoFiscalService.moeda;
import static br.com.aetos.sig.executivo.ProjecaoFiscalService.pct;

/**
 * A matematica do simulador, pura (sem banco, sem relogio): recebe a BASE (os numeros reais ja lidos) e as
 * premissas e devolve o cenario. Nada aqui escreve em lugar nenhum.
 *
 * Modelo (cada simplificacao esta nos {@code pressupostos} que a tela mostra):
 *  - Pessoal: despesa' = despesa + despesa x reajuste% x (mesesDeEfeito/12) + novos x salario x (1 + encargos%) x
 *    mesesDeEfeito; RCL' = RCL x (1 - queda%). Percentual' = despesa' / RCL'.
 *  - Minimos: o VALOR aplicado em ensino/saude nao muda; a base de receita cai com a queda, entao o % aplicado sobe.
 *  - Caixa: a disponibilidade liquida atual (caixa livre - obrigacoes) menos, a cada mes, a receita que deixa de
 *    entrar (receita mensal x queda%) e o custo adicional de pessoal.
 */
public final class SimuladorCalculo {

    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final BigDecimal DOZE = BigDecimal.valueOf(12);
    /** Encargos patronais usados quando a folha carregada nao permite calcular. */
    static final BigDecimal ENCARGOS_PADRAO_PCT = new BigDecimal("22.0");

    private SimuladorCalculo() {}

    public record MinimoBase(String area, String fundamento, BigDecimal minimoPct, BigDecimal aplicadoPct) {}

    /** Os numeros reais de que o cenario parte. Campos nulos = dado ausente (o bloco correspondente e omitido). */
    public record Base(LocalDate competenciaLrf, BigDecimal rcl12m, BigDecimal despesaPessoal12m,
                       BigDecimal limitePct, BigDecimal alertaPctDoLimite, BigDecimal prudencialPctDoLimite,
                       BigDecimal encargosPct, BigDecimal receitaMensal,
                       BigDecimal caixaLivre, BigDecimal obrigacoesAPagar,
                       List<MinimoBase> minimos, LocalDate competenciaMinimos, BigDecimal baseAnualReceita) {}

    // ------------------------------------------------------------------ pessoal

    public static Pessoal pessoal(Base b, Premissas p) {
        BigDecimal encargos = b.encargosPct() == null ? ENCARGOS_PADRAO_PCT : b.encargosPct();
        BigDecimal meses = BigDecimal.valueOf(p.mesesDeEfeito());

        BigDecimal impactoReajuste = b.despesaPessoal12m().multiply(p.reajusteSalarialPct()).divide(CEM, 6, RoundingMode.HALF_UP)
                .multiply(meses).divide(DOZE, 2, RoundingMode.HALF_UP);
        BigDecimal custoNovos = BigDecimal.valueOf(p.novosServidores()).multiply(p.salarioMedioNovos())
                .multiply(BigDecimal.ONE.add(encargos.divide(CEM, 6, RoundingMode.HALF_UP))).multiply(meses)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal despesa2 = b.despesaPessoal12m().add(impactoReajuste).add(custoNovos);
        BigDecimal rcl2 = b.rcl12m().multiply(BigDecimal.ONE.subtract(p.quedaArrecadacaoPct().divide(CEM, 6, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal pctBase = pct12(b.despesaPessoal12m(), b.rcl12m());
        BigDecimal pctCenario = rcl2.signum() <= 0 ? CEM : pct12(despesa2, rcl2);
        BigDecimal limite = b.limitePct();
        NivelLrf nivelBase = NivelLrf.classificar(pctBase, limite, b.alertaPctDoLimite(), b.prudencialPctDoLimite());
        NivelLrf nivelCenario = NivelLrf.classificar(pctCenario, limite, b.alertaPctDoLimite(), b.prudencialPctDoLimite());

        BigDecimal folgaBase = teto(limite, b.rcl12m()).subtract(b.despesaPessoal12m()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal folgaCenario = teto(limite, rcl2).subtract(despesa2).setScale(2, RoundingMode.HALF_UP);
        BigDecimal limiarPrud = NivelLrf.limiar(limite, b.prudencialPctDoLimite());

        BigDecimal maxPrud = reajusteMaximo(limiarPrud, rcl2, b.despesaPessoal12m(), custoNovos, meses);
        BigDecimal maxLegal = reajusteMaximo(limite, rcl2, b.despesaPessoal12m(), custoNovos, meses);

        Risco risco = switch (nivelCenario) {
            case EXCEDIDO, PRUDENCIAL -> Risco.CRITICO;
            case ALERTA -> Risco.ATENCAO;
            case OK -> Risco.SEGURO;
        };
        String msg = switch (nivelCenario) {
            case EXCEDIDO -> "O cenário estoura o limite legal: " + pct(pctCenario) + " da RCL (limite de " + pct(limite)
                    + "), um excesso de " + moeda(folgaCenario.negate()) + ". Aplicam-se as vedações do art. 22 da LRF.";
            case PRUDENCIAL -> "O cenário passa do limite prudencial (" + pct(limiarPrud) + "): " + pct(pctCenario)
                    + " da RCL. Ficam vedados reajustes e contratações (art. 22). Folga até o limite legal: " + moeda(folgaCenario) + ".";
            case ALERTA -> "O cenário entra em alerta: " + pct(pctCenario) + " da RCL, acima de "
                    + pct(NivelLrf.limiar(limite, b.alertaPctDoLimite())) + ". Folga até o limite legal: " + moeda(folgaCenario) + ".";
            case OK -> "O cenário fica dentro do limite: " + pct(pctCenario) + " da RCL (limite de " + pct(limite)
                    + "). Folga até o limite legal: " + moeda(folgaCenario) + ".";
        };
        return new Pessoal(pctBase, nivelBase, pctCenario, nivelCenario, pctCenario.subtract(pctBase).setScale(2, RoundingMode.HALF_UP),
                limite, NivelLrf.limiar(limite, b.alertaPctDoLimite()), limiarPrud,
                b.despesaPessoal12m(), despesa2, b.rcl12m(), rcl2, impactoReajuste, custoNovos,
                folgaBase, folgaCenario, maxPrud, maxLegal, risco, msg);
    }

    private static BigDecimal pct12(BigDecimal despesa, BigDecimal rcl) {
        return despesa.multiply(CEM).divide(rcl, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal teto(BigDecimal limitePct, BigDecimal rcl) {
        return rcl.multiply(limitePct).divide(CEM, 2, RoundingMode.HALF_UP);
    }

    /**
     * Maior reajuste (%) que cabe ate o {@code limiarPct} com a RCL e as contratacoes do cenario. Nulo se nao da para
     * calcular (sem despesa); 0 se nem sem reajuste cabe.
     */
    static BigDecimal reajusteMaximo(BigDecimal limiarPct, BigDecimal rclCenario, BigDecimal despesa, BigDecimal custoNovos, BigDecimal meses) {
        if (despesa.signum() <= 0 || meses.signum() <= 0) {
            return null;
        }
        BigDecimal espaco = teto(limiarPct, rclCenario).subtract(despesa).subtract(custoNovos);
        BigDecimal denom = despesa.multiply(meses).divide(DOZE, 6, RoundingMode.HALF_UP);
        return espaco.divide(denom, 6, RoundingMode.HALF_UP).multiply(CEM).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    // ------------------------------------------------------------------ minimos

    public static List<MinimoSimulado> minimos(Base b, Premissas p) {
        List<MinimoSimulado> out = new ArrayList<>();
        if (b.minimos() == null) {
            return out;
        }
        BigDecimal fator = BigDecimal.ONE.subtract(p.quedaArrecadacaoPct().divide(CEM, 6, RoundingMode.HALF_UP));
        BigDecimal baseCenario = b.baseAnualReceita() == null ? null : b.baseAnualReceita().multiply(fator).setScale(2, RoundingMode.HALF_UP);
        for (MinimoBase m : b.minimos()) {
            BigDecimal depois = m.aplicadoPct();
            if (baseCenario != null && baseCenario.signum() > 0) {
                // o valor aplicado fica; a base encolheu: o % sobe (limitado a 100)
                depois = m.aplicadoPct().multiply(b.baseAnualReceita()).divide(baseCenario, 2, RoundingMode.HALF_UP).min(CEM);
            }
            Minimo antes = ProjecaoFiscalService.avaliarMinimo(m.area(), m.fundamento(), m.minimoPct(), m.aplicadoPct(), b.competenciaMinimos(), b.baseAnualReceita());
            Minimo apos = ProjecaoFiscalService.avaliarMinimo(m.area(), m.fundamento(), m.minimoPct(), depois, b.competenciaMinimos(), baseCenario);
            boolean piorou = rank(apos.risco()) > rank(antes.risco());
            out.add(new MinimoSimulado(m.area(), m.aplicadoPct(), depois, apos, piorou));
        }
        return out;
    }

    // ------------------------------------------------------------------ caixa

    /** Nulo sem caixa carregado. */
    public static Caixa caixa(Base b, Premissas p, Pessoal pessoal) {
        if (b.caixaLivre() == null) {
            return null;
        }
        BigDecimal obrigacoes = b.obrigacoesAPagar() == null ? BigDecimal.ZERO : b.obrigacoesAPagar();
        BigDecimal disponibilidade = b.caixaLivre().subtract(obrigacoes).setScale(2, RoundingMode.HALF_UP);
        BigDecimal perda = b.receitaMensal() == null ? BigDecimal.ZERO
                : b.receitaMensal().multiply(p.quedaArrecadacaoPct()).divide(CEM, 2, RoundingMode.HALF_UP);
        BigDecimal encargos = b.encargosPct() == null ? ENCARGOS_PADRAO_PCT : b.encargosPct();
        // custo mensal do reajuste: a despesa de 12 meses / 12 x reajuste%; das contratacoes: salario x (1 + encargos)
        BigDecimal custoReajuste = b.despesaPessoal12m().multiply(p.reajusteSalarialPct()).divide(CEM, 6, RoundingMode.HALF_UP)
                .divide(DOZE, 2, RoundingMode.HALF_UP);
        BigDecimal custoNovos = BigDecimal.valueOf(p.novosServidores()).multiply(p.salarioMedioNovos())
                .multiply(BigDecimal.ONE.add(encargos.divide(CEM, 6, RoundingMode.HALF_UP))).setScale(2, RoundingMode.HALF_UP);
        BigDecimal custoAdicional = custoReajuste.add(custoNovos);
        BigDecimal impacto = perda.add(custoAdicional);

        List<PontoCaixa> serie = new ArrayList<>();
        Integer ruptura = null;
        for (int mes = 1; mes <= p.horizonteMeses(); mes++) {
            BigDecimal cenario = disponibilidade.subtract(impacto.multiply(BigDecimal.valueOf(mes))).setScale(2, RoundingMode.HALF_UP);
            serie.add(new PontoCaixa(mes, disponibilidade, cenario));
            if (ruptura == null && cenario.signum() < 0 && disponibilidade.signum() >= 0) {
                ruptura = mes;
            }
        }
        BigDecimal fim = serie.get(serie.size() - 1).cenario();
        Risco risco;
        String msg;
        if (disponibilidade.signum() < 0) {
            risco = Risco.CRITICO;
            msg = "O caixa livre já não cobre as obrigações (" + moeda(disponibilidade) + ") antes de qualquer cenário.";
        } else if (ruptura != null) {
            risco = ruptura <= 6 ? Risco.CRITICO : Risco.ATENCAO;
            msg = "O caixa livre acaba no " + ruptura + "º mês do cenário (impacto de " + moeda(impacto) + " por mês); em "
                    + p.horizonteMeses() + " meses faltariam " + moeda(fim.negate()) + ".";
        } else if (impacto.signum() > 0) {
            risco = Risco.SEGURO;
            msg = "O caixa livre aguenta o cenário: sobram " + moeda(fim) + " em " + p.horizonteMeses() + " meses (impacto de "
                    + moeda(impacto) + " por mês).";
        } else {
            risco = Risco.SEGURO;
            msg = "Sem impacto no caixa: disponibilidade líquida de " + moeda(disponibilidade) + ".";
        }
        return new Caixa(disponibilidade, perda, custoAdicional, impacto, serie, ruptura, risco, msg);
    }

    // ------------------------------------------------------------------ veredito

    public static Risco veredito(Pessoal pessoal, List<MinimoSimulado> minimos, Caixa caixa) {
        int pior = rank(pessoal.risco());
        for (MinimoSimulado m : minimos) pior = Math.max(pior, rank(m.depois().risco()));
        if (caixa != null) pior = Math.max(pior, rank(caixa.risco()));
        return Risco.values()[pior];
    }

    /** O que mudou para pior por causa do cenario, em frases (o que a tela destaca). */
    public static List<String> alertas(Pessoal pessoal, List<MinimoSimulado> minimos, Caixa caixa) {
        List<String> out = new ArrayList<>();
        if (pessoal.nivelCenario() != NivelLrf.OK) out.add(pessoal.mensagem());
        for (MinimoSimulado m : minimos) {
            if (m.piorou() || m.depois().risco() == Risco.CRITICO) out.add(m.depois().mensagem());
        }
        if (caixa != null && caixa.risco() != Risco.SEGURO) out.add(caixa.mensagem());
        return out;
    }

    private static int rank(Risco r) {
        return r.ordinal();   // SEGURO < ATENCAO < CRITICO
    }
}
