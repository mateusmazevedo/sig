package br.com.aetos.sig.shared.tenant;

import java.math.BigDecimal;

/** Parametros legais e de politica do municipio (tabela tenant). */
public record TenantParametros(
        BigDecimal limiteAditivoGeralPct,
        BigDecimal limiteAditivoReformaPct,
        ModoBloqueio modoBloqueioPagamento,
        BigDecimal limiteLrfPessoalPct,
        BigDecimal lrfAlertaPct,
        BigDecimal lrfPrudencialPct) {

    public enum ModoBloqueio { ALERTA, BLOQUEIO }

    /** Lei 14.133/21, art. 125: 25% em geral; 50% para reforma de edificio ou equipamento. */
    public BigDecimal limiteAditivo(boolean reformaDeEdificioOuEquipamento) {
        return reformaDeEdificioOuEquipamento ? limiteAditivoReformaPct : limiteAditivoGeralPct;
    }
}
