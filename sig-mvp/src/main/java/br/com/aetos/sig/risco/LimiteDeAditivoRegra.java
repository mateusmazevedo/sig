package br.com.aetos.sig.risco;

import br.com.aetos.sig.contrato.Contrato;
import br.com.aetos.sig.processo.Processo;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;

/**
 * Lei 14.133/2021, art. 125: os acrescimos unilaterais ao contrato ficam limitados a 25% do valor inicial
 * (50% para reforma de edificio ou equipamento). O teto de CADA contrato esta em limite_acrescimo_pct.
 *
 * Conta: (acrescimo ja acumulado + valor deste processo) / teto em reais.
 *   - de 100% para cima: VERMELHO (o aditivo estoura o teto: o banco tambem recusaria aplica-lo);
 *   - de 80% ate 100%: AMARELO (perto do teto: pouca folga para novos aditivos);
 *   - abaixo disso: nada a apontar.
 * Sem contrato ou sem valor no processo, nao ha o que conferir.
 */
@Component
public class LimiteDeAditivoRegra implements RegraDeRisco {

    public static final String CODIGO = "LIMITE_ADITIVO";
    static final BigDecimal LIMIAR_ATENCAO = new BigDecimal("0.80");   // fracao do teto
    private static final BigDecimal CEM = BigDecimal.valueOf(100);
    private static final String FUNDAMENTO = "Lei 14.133/2021, art. 125";

    @Override
    public List<Achado> avaliar(ContextoDeRisco ctx) {
        Processo p = ctx.processo();
        Contrato c = ctx.contrato();
        if (c == null || p.getValorEnvolvido() == null) return List.of();

        BigDecimal teto = c.limiteAcrescimoValor();
        if (teto.signum() == 0) return List.of();

        BigDecimal projetado = c.getAcrescimoAcumulado().add(p.getValorEnvolvido());
        // a decisao compara em REAIS (sem arredondar antes): 2.500.000,01 passa do teto; 1.999.999,99 nao chega a 80%
        BigDecimal usoDoTeto = projetado.divide(teto, 4, RoundingMode.HALF_UP);        // so para exibir
        BigDecimal pctProjetado = projetado.multiply(CEM).divide(c.getValorInicial(), 2, RoundingMode.HALF_UP);

        NivelRisco nivel;
        String titulo;
        if (projetado.compareTo(teto) > 0) {
            nivel = NivelRisco.VERMELHO;
            titulo = "Estoura o teto de aditivos";
        } else if (projetado.compareTo(teto.multiply(LIMIAR_ATENCAO)) >= 0) {
            nivel = NivelRisco.AMARELO;
            titulo = "Perto do teto de aditivos";
        } else {
            return List.of();
        }

        String detalhe = "Com este aditivo, os acréscimos chegam a %s%% do valor inicial do contrato %s/%d, para um teto de %s%% (%s%% do teto usado)."
                .formatted(fmt(pctProjetado), c.getNumero(), c.getAno(), fmt(c.getLimiteAcrescimoPct()),
                        fmt(usoDoTeto.multiply(CEM)));
        return List.of(new Achado(CODIGO, nivel, titulo, detalhe, FUNDAMENTO, Map.of(
                "contrato", c.getNumero() + "/" + c.getAno(),
                "valorAditivo", p.getValorEnvolvido(),
                "acrescimoAcumulado", c.getAcrescimoAcumulado(),
                "tetoValor", teto,
                "tetoPct", c.getLimiteAcrescimoPct(),
                "acrescimoProjetadoPct", pctProjetado,
                "usoDoTetoPct", usoDoTeto.multiply(CEM).setScale(1, RoundingMode.HALF_UP))));
    }

    /** 21,1 -> "21,1"; 25,00 -> "25". Sem dependencia de locale do servidor. */
    private static String fmt(BigDecimal v) {
        BigDecimal r = v.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros();
        if (r.scale() < 0) r = r.setScale(0);
        return r.toPlainString().replace('.', ',');
    }
}
