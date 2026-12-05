package br.com.aetos.sig.executivo;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Situacao da despesa com pessoal (LRF, Executivo municipal). Percentuais em % da RCL.
 *  - ALERTA:     acima de 90% do limite (art. 59, par. 1o, II)  => 48,6% quando o limite e 54%
 *  - PRUDENCIAL: acima de 95% do limite (art. 22, par. unico)   => 51,3%
 *  - EXCEDIDO:   acima do limite        (art. 20, III, b)       => 54%
 * "Acima" e estrito: exatamente no limite ainda nao e excesso. Mesma regra do utils/lrf.ts do front.
 */
public enum NivelLrf {
    OK, ALERTA, PRUDENCIAL, EXCEDIDO;

    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    /** Limiar em % da RCL: limite x (pctDoLimite / 100), com 2 casas. */
    public static BigDecimal limiar(BigDecimal limite, BigDecimal pctDoLimite) {
        return limite.multiply(pctDoLimite).divide(CEM, 2, RoundingMode.HALF_UP);
    }

    public static NivelLrf classificar(BigDecimal percentual, BigDecimal limite,
                                       BigDecimal alertaPctDoLimite, BigDecimal prudencialPctDoLimite) {
        if (percentual.compareTo(limite) > 0) return EXCEDIDO;
        if (percentual.compareTo(limiar(limite, prudencialPctDoLimite)) > 0) return PRUDENCIAL;
        if (percentual.compareTo(limiar(limite, alertaPctDoLimite)) > 0) return ALERTA;
        return OK;
    }
}
