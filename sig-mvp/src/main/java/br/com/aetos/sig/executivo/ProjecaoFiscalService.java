package br.com.aetos.sig.executivo;

import br.com.aetos.sig.fiscal.MinimoConstitucional;
import br.com.aetos.sig.fiscal.MinimoConstitucionalRepository;
import br.com.aetos.sig.fiscal.ReceitaFonte;
import br.com.aetos.sig.fiscal.ReceitaFonteRepository;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Cruzamento;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Minimo;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Pessoal;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Projecao;
import br.com.aetos.sig.executivo.ProjecaoFiscalDto.Risco;
import br.com.aetos.sig.secretaria.EscopoSecretaria;
import br.com.aetos.sig.shared.tenant.TenantContext;
import br.com.aetos.sig.shared.tenant.TenantParametros;
import br.com.aetos.sig.shared.tenant.TenantParametrosRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Termometro fiscal: em vez de so mostrar o % de hoje, diz para onde ele vai.
 *
 * <ul>
 *   <li><b>Pessoal (LRF):</b> regressao linear (minimos quadrados) do % de pessoal sobre a RCL nas ultimas apuracoes
 *       mensais (ate 6). A inclinacao e a tendencia em pontos percentuais por mes; dela sai em quantos meses o % cruza
 *       o limiar prudencial (95% do limite) e o limite legal. Horizonte de 24 meses: alem disso, "nao cruza".</li>
 *   <li><b>Minimos (ensino e saude):</b> diferenca entre o minimo e o % aplicado, convertida em reais sobre a base
 *       anual estimada, dividida pelos meses que restam no exercicio.</li>
 * </ul>
 * A matematica fica em metodos estaticos puros (testados sem banco). Os dados vem so do municipio da requisicao
 * (filtro do Hibernate + RLS). Usuario de secretaria nao ve os minimos (sao do municipio inteiro).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjecaoFiscalService {

    static final int JANELA_APURACOES = 6;
    static final int HORIZONTE_MESES = 24;
    /** Abaixo disto (p.p./mes) a tendencia e considerada estavel: nao projeta cruzamento. */
    static final BigDecimal TENDENCIA_MINIMA = new BigDecimal("0.01");
    /** Ate quantos meses para o prudencial o risco ja e CRITICO; ate o dobro, ATENCAO. */
    static final int MESES_CRITICOS = 6;
    static final int MESES_ATENCAO = 12;
    static final BigDecimal MARGEM_CURTA_PP = BigDecimal.ONE;
    static final int MESES_MINIMO_CRITICO = 3;

    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");
    private static final String[] MESES = {"jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez"};

    private final LrfApuracaoRepository apuracoes;
    private final TenantParametrosRepository parametros;
    private final MinimoConstitucionalRepository minimos;
    private final ReceitaFonteRepository receitas;
    private final EscopoSecretaria escopo;
    private final Clock clock;

    public Projecao projetar() {
        Pessoal pessoal = projetarPessoal().orElse(null);
        List<Minimo> pisos = escopo.atual().restrito() ? List.of() : projetarMinimos();
        boolean baseEstimada = !pisos.isEmpty() && pisos.stream().anyMatch(m -> m.valorAAplicar() != null);
        return new Projecao(LocalDate.now(clock), pessoal, pisos, baseEstimada);
    }

    // ------------------------------------------------------------------ pessoal

    private java.util.Optional<Pessoal> projetarPessoal() {
        List<LrfApuracaoMensal> recentes = new ArrayList<>(apuracoes.findTop12ByOrderByCompetenciaDesc());
        if (recentes.isEmpty()) {
            return java.util.Optional.empty();
        }
        recentes.sort(Comparator.comparing(LrfApuracaoMensal::getCompetencia));
        List<LrfApuracaoMensal> janela = recentes.subList(Math.max(0, recentes.size() - JANELA_APURACOES), recentes.size());
        List<Ponto> pontos = janela.stream()
                .map(a -> new Ponto(YearMonth.from(a.getCompetencia()), percentual(a)))
                .toList();
        LrfApuracaoMensal ultima = janela.get(janela.size() - 1);
        TenantParametros p = parametros.buscar(TenantContext.require());
        return java.util.Optional.of(avaliarPessoal(ultima.getCompetencia(), pontos, p.limiteLrfPessoalPct(),
                p.lrfAlertaPct(), p.lrfPrudencialPct()));
    }

    private static BigDecimal percentual(LrfApuracaoMensal a) {
        return a.getDespesaPessoal12m().multiply(CEM).divide(a.getRcl12m(), 4, RoundingMode.HALF_UP);
    }

    /** Um ponto da serie: o % de pessoal sobre a RCL apurado em um mes. */
    public record Ponto(YearMonth mes, BigDecimal percentual) {}

    /** Avalia a serie (em ordem cronologica) contra os limites. Pura: sem banco, sem relogio. */
    public static Pessoal avaliarPessoal(LocalDate competencia, List<Ponto> serie, BigDecimal limite,
                                         BigDecimal alertaPctDoLimite, BigDecimal prudencialPctDoLimite) {
        Ponto ultimo = serie.get(serie.size() - 1);
        BigDecimal atual = ultimo.percentual().setScale(2, RoundingMode.HALF_UP);
        BigDecimal limiarPrudencial = NivelLrf.limiar(limite, prudencialPctDoLimite);
        NivelLrf nivel = NivelLrf.classificar(atual, limite, alertaPctDoLimite, prudencialPctDoLimite);

        BigDecimal tendencia = tendenciaPorMes(serie);
        Cruzamento prud = cruzamento(limiarPrudencial, atual, tendencia, ultimo.mes());
        Cruzamento legal = cruzamento(limite, atual, tendencia, ultimo.mes());
        BigDecimal em6 = tendencia == null ? null : atual.add(tendencia.multiply(BigDecimal.valueOf(6))).setScale(2, RoundingMode.HALF_UP);

        Risco risco;
        String msg;
        if (nivel == NivelLrf.EXCEDIDO) {
            risco = Risco.CRITICO;
            msg = "Limite legal de " + pct(limite) + " excedido (" + pct(atual) + "). Aplicam-se as vedações do art. 22 da LRF e o prazo de recondução do art. 23.";
        } else if (nivel == NivelLrf.PRUDENCIAL) {
            risco = Risco.CRITICO;
            msg = "Acima do limite prudencial (" + pct(limiarPrudencial) + "), em " + pct(atual) + ". "
                    + descreverCruzamento("do limite legal de " + pct(limite), legal, tendencia);
        } else if (prud.meses() != null && prud.meses() <= MESES_CRITICOS) {
            risco = Risco.CRITICO;
            msg = descreverCruzamento("do limite prudencial (" + pct(limiarPrudencial) + ")", prud, tendencia);
        } else if (nivel == NivelLrf.ALERTA || (prud.meses() != null && prud.meses() <= MESES_ATENCAO)) {
            risco = Risco.ATENCAO;
            msg = prud.meses() != null
                    ? descreverCruzamento("do limite prudencial (" + pct(limiarPrudencial) + ")", prud, tendencia)
                    : "Em alerta (" + pct(atual) + "), sem rompimento do limite prudencial projetado pela tendência atual.";
        } else {
            risco = Risco.SEGURO;
            msg = tendencia == null
                    ? "Dentro do limite (" + pct(atual) + "). Faltam apurações para projetar a tendência."
                    : "Dentro do limite (" + pct(atual) + "). Sem rompimento do limite prudencial projetado nos próximos "
                            + HORIZONTE_MESES + " meses.";
        }
        return new Pessoal(competencia, atual, tendencia, serie.size(), nivel, prud, legal, em6, risco, msg);
    }

    /**
     * Inclinacao da reta de minimos quadrados do % sobre o tempo (em meses corridos, tolera meses sem apuracao).
     * Nulo com menos de 2 pontos.
     */
    public static BigDecimal tendenciaPorMes(List<Ponto> serie) {
        int n = serie.size();
        if (n < 2) {
            return null;
        }
        YearMonth base = serie.get(0).mes();
        double somaX = 0, somaY = 0, somaXY = 0, somaXX = 0;
        for (Ponto p : serie) {
            double x = java.time.temporal.ChronoUnit.MONTHS.between(base, p.mes());
            double y = p.percentual().doubleValue();
            somaX += x;
            somaY += y;
            somaXY += x * y;
            somaXX += x * x;
        }
        double denominador = n * somaXX - somaX * somaX;
        if (denominador == 0) {
            return null;
        }
        return BigDecimal.valueOf((n * somaXY - somaX * somaY) / denominador).setScale(3, RoundingMode.HALF_UP);
    }

    /** Meses ate o % atingir o limiar: 0 se ja passou; nulo se a tendencia e estavel/queda ou passa do horizonte. */
    public static Cruzamento cruzamento(BigDecimal limiar, BigDecimal atual, BigDecimal tendencia, YearMonth ultimoMes) {
        if (atual.compareTo(limiar) > 0) {
            return new Cruzamento(limiar, 0, ultimoMes.atDay(1));
        }
        if (tendencia == null || tendencia.compareTo(TENDENCIA_MINIMA) < 0) {
            return new Cruzamento(limiar, null, null);
        }
        // "ultrapassa": o primeiro mes em que atual + tendencia * m fica ESTRITAMENTE acima do limiar
        int meses = limiar.subtract(atual).divide(tendencia, 0, RoundingMode.FLOOR).intValue() + 1;
        if (meses > HORIZONTE_MESES) {
            return new Cruzamento(limiar, null, null);
        }
        return new Cruzamento(limiar, meses, ultimoMes.plusMonths(meses).atDay(1));
    }

    private static String descreverCruzamento(String alvo, Cruzamento c, BigDecimal tendencia) {
        if (c.meses() == null) {
            return "Sem rompimento " + alvo + " projetado pela tendência atual.";
        }
        if (c.meses() == 0) {
            return "O limite " + alvo.replaceFirst("^do limite ", "") + " já foi atingido.";
        }
        return "Projeção de rompimento " + alvo + " em " + c.meses() + (c.meses() == 1 ? " mês" : " meses")
                + " (" + mesAno(c.previsto()) + "), no ritmo atual de " + sinal(tendencia) + " p.p. ao mês.";
    }

    // ------------------------------------------------------------------ minimos

    private List<Minimo> projetarMinimos() {
        var ultimo = minimos.findFirstByOrderByCompetenciaDesc();
        if (ultimo.isEmpty()) {
            return List.of();
        }
        LocalDate comp = ultimo.get().getCompetencia();
        List<MinimoConstitucional> linhas = minimos.findByCompetenciaOrderByAreaAsc(comp);
        BigDecimal base = receitas.findByCompetenciaOrderByFonteAsc(comp).stream()
                .map(ReceitaFonte::getPrevisaoAnual).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal baseAnual = base.signum() > 0 ? base : null;
        return linhas.stream()
                .map(m -> avaliarMinimo(m.getArea(), m.getFundamento(), m.getMinimoPct(), m.getAplicadoPct(), comp, baseAnual))
                .toList();
    }

    /** Pura: o que falta para o minimo e quanto isso pesa por mes ate dezembro. {@code baseAnual} nulo = sem R$. */
    public static Minimo avaliarMinimo(String area, String fundamento, BigDecimal minimoPct, BigDecimal aplicadoPct,
                                       LocalDate competencia, BigDecimal baseAnual) {
        int restantes = 12 - competencia.getMonthValue();
        BigDecimal falta = minimoPct.subtract(aplicadoPct).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        String fim = "dez/" + competencia.getYear();

        if (falta.signum() == 0) {
            BigDecimal folga = aplicadoPct.subtract(minimoPct).setScale(2, RoundingMode.HALF_UP);
            boolean curta = folga.compareTo(MARGEM_CURTA_PP) < 0;
            return new Minimo(area, fundamento, minimoPct, aplicadoPct, falta, BigDecimal.ZERO, BigDecimal.ZERO, restantes,
                    curta ? "MARGEM_CURTA" : "CUMPRIDO", curta ? Risco.ATENCAO : Risco.SEGURO,
                    curta ? area + ": mínimo de " + pct(minimoPct) + " cumprido, mas com folga de apenas " + pct(folga)
                            + ". Acompanhe até " + fim + "."
                          : area + ": mínimo de " + pct(minimoPct) + " cumprido (" + pct(aplicadoPct) + " aplicados).");
        }
        BigDecimal valor = baseAnual == null ? null
                : baseAnual.multiply(falta).divide(CEM, 2, RoundingMode.HALF_UP);
        BigDecimal porMes = valor == null || restantes <= 0 ? null
                : valor.divide(BigDecimal.valueOf(restantes), 2, RoundingMode.HALF_UP);
        Risco risco = restantes <= MESES_MINIMO_CRITICO ? Risco.CRITICO : Risco.ATENCAO;

        StringBuilder msg = new StringBuilder(area).append(": faltam ")
                .append(valor != null ? moeda(valor) + " (" + pct(falta) + " da base)" : pct(falta) + " da base")
                .append(" para o mínimo de ").append(pct(minimoPct)).append(" até ").append(fim);
        if (restantes <= 0) {
            msg.append(". O exercício já está no último mês.");
        } else if (porMes != null) {
            msg.append(" (").append(moeda(porMes)).append(" por mês, ").append(restantes)
                    .append(restantes == 1 ? " mês restante)." : " meses restantes).");
        } else {
            msg.append(" (").append(restantes).append(restantes == 1 ? " mês restante)." : " meses restantes).");
        }
        return new Minimo(area, fundamento, minimoPct, aplicadoPct, falta, valor, porMes, restantes, "A_CUMPRIR", risco, msg.toString());
    }

    // ------------------------------------------------------------------ formatacao

    static String pct(BigDecimal v) {
        NumberFormat nf = NumberFormat.getNumberInstance(PT_BR);
        nf.setMinimumFractionDigits(1);
        nf.setMaximumFractionDigits(2);
        return nf.format(v) + "%";
    }

    static String sinal(BigDecimal v) {
        NumberFormat nf = NumberFormat.getNumberInstance(PT_BR);
        nf.setMinimumFractionDigits(2);
        nf.setMaximumFractionDigits(2);
        return (v.signum() >= 0 ? "+" : "") + nf.format(v);
    }

    /** "R$ 4,2 mi", "R$ 350 mil" ou "R$ 1.250": legivel na tela e no PDF. */
    static String moeda(BigDecimal v) {
        BigDecimal abs = v.abs();
        NumberFormat nf = NumberFormat.getNumberInstance(PT_BR);
        nf.setMaximumFractionDigits(1);
        if (abs.compareTo(BigDecimal.valueOf(1_000_000)) >= 0) {
            return "R$ " + nf.format(v.divide(BigDecimal.valueOf(1_000_000), 2, RoundingMode.HALF_UP)) + " mi";
        }
        if (abs.compareTo(BigDecimal.valueOf(10_000)) >= 0) {
            return "R$ " + nf.format(v.divide(BigDecimal.valueOf(1_000), 1, RoundingMode.HALF_UP)) + " mil";
        }
        NumberFormat inteiro = NumberFormat.getIntegerInstance(PT_BR);
        return "R$ " + inteiro.format(v.setScale(0, RoundingMode.HALF_UP));
    }

    static String mesAno(LocalDate d) {
        return MESES[d.getMonthValue() - 1] + "/" + d.getYear();
    }
}
