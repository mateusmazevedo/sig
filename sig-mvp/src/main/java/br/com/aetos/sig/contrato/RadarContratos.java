package br.com.aetos.sig.contrato;

import br.com.aetos.sig.contrato.Contrato.NivelAlertaAditivo;
import br.com.aetos.sig.contrato.ContratoDto.FaixaVencimento;
import br.com.aetos.sig.contrato.ContratoDto.PrioridadeRadar;
import br.com.aetos.sig.contrato.ContratoDto.RadarItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Regras puras do Radar de Contratos (sem banco): decide se um contrato vigente entra no radar, por que e com que
 * prioridade.
 *
 * Entra quem: vence em ate 90 dias (ou ja venceu sem encerramento), usou ao menos 80% do limite de acrescimos
 * (ATENCAO, CRITICO ou ESGOTADO: a regua do proprio contrato) ou nao tem fiscal designado (Lei 14.133, art. 117).
 * Prioridade: CRITICA se vencido, vence em ate 30 dias ou aditivo CRITICO/ESGOTADO; ALTA se vence em ate 60 dias,
 * aditivo em ATENCAO ou sem fiscal; MEDIA nos demais (vence em ate 90 dias).
 */
public final class RadarContratos {

    public static final int LIMITE_ITENS = 50;

    private static final BigDecimal CEM = BigDecimal.valueOf(100);

    private RadarContratos() {}

    public static Optional<RadarItem> classificar(Contrato c, LocalDate hoje) {
        if (c.getStatus() != Contrato.Status.VIGENTE) {
            return Optional.empty();
        }
        long dias = c.diasParaVencimento(hoje);
        FaixaVencimento faixa = dias < 0 ? FaixaVencimento.VENCIDO
                : dias <= 30 ? FaixaVencimento.ATE_30
                : dias <= 60 ? FaixaVencimento.ATE_60
                : dias <= 90 ? FaixaVencimento.ATE_90 : null;
        NivelAlertaAditivo nivel = c.nivelAlertaAditivo();
        boolean aditivoNoLimite = nivel != NivelAlertaAditivo.NORMAL;
        boolean semFiscal = c.getFiscalUsuario() == null || c.getFiscalUsuario().isBlank();
        if (faixa == null && !aditivoNoLimite && !semFiscal) {
            return Optional.empty();
        }

        BigDecimal limiteValor = c.limiteAcrescimoValor();
        BigDecimal uso = limiteValor.signum() == 0 ? CEM
                : c.getAcrescimoAcumulado().multiply(CEM).divide(limiteValor, 1, RoundingMode.HALF_UP);

        List<String> motivos = new ArrayList<>();
        if (faixa == FaixaVencimento.VENCIDO) {
            motivos.add("Vigência encerrada há " + (-dias) + (dias == -1 ? " dia" : " dias") + " e o contrato segue vigente no cadastro");
        } else if (faixa != null) {
            motivos.add(dias == 0 ? "Vence hoje" : "Vence em " + dias + (dias == 1 ? " dia" : " dias"));
        }
        if (aditivoNoLimite) {
            motivos.add(nivel == NivelAlertaAditivo.ESGOTADO
                    ? "Limite de acréscimos esgotado (" + c.getLimiteAcrescimoPct().stripTrailingZeros().toPlainString() + "%): não comporta novo aditivo de valor"
                    : "Aditivos em " + uso.stripTrailingZeros().toPlainString() + "% do limite legal de "
                            + c.getLimiteAcrescimoPct().stripTrailingZeros().toPlainString() + "%");
        }
        if (semFiscal) {
            motivos.add("Sem fiscal designado");
        }

        PrioridadeRadar prioridade;
        if (faixa == FaixaVencimento.VENCIDO || faixa == FaixaVencimento.ATE_30
                || nivel == NivelAlertaAditivo.CRITICO || nivel == NivelAlertaAditivo.ESGOTADO) {
            prioridade = PrioridadeRadar.CRITICA;
        } else if (faixa == FaixaVencimento.ATE_60 || nivel == NivelAlertaAditivo.ATENCAO || semFiscal) {
            prioridade = PrioridadeRadar.ALTA;
        } else {
            prioridade = PrioridadeRadar.MEDIA;
        }

        return Optional.of(new RadarItem(c.getId(), c.getNumero(), c.getAno(), c.getObjeto(), c.getSecretariaNome(),
                c.getFornecedorRazaoSocial(), c.getValorAtual(), c.getVigenciaFimAtual(), dias, faixa, nivel, uso,
                c.getLimiteAcrescimoPct(), semFiscal, prioridade, List.copyOf(motivos), null));
    }

    /** Mais urgente primeiro: prioridade, depois o vencimento mais proximo, depois o maior valor. */
    public static final Comparator<RadarItem> MAIS_URGENTE_PRIMEIRO = Comparator
            .comparing(RadarItem::prioridade)
            .thenComparingLong(RadarItem::diasParaVencer)
            .thenComparing(RadarItem::valorAtual, Comparator.reverseOrder());

    public static ContratoDto.RadarResumo resumir(List<RadarItem> itens) {
        return new ContratoDto.RadarResumo(
                itens.stream().filter(i -> i.faixa() == FaixaVencimento.VENCIDO).count(),
                itens.stream().filter(i -> i.faixa() == FaixaVencimento.ATE_30).count(),
                itens.stream().filter(i -> i.faixa() == FaixaVencimento.ATE_30 || i.faixa() == FaixaVencimento.ATE_60).count(),
                itens.stream().filter(i -> i.faixa() != null && i.faixa() != FaixaVencimento.VENCIDO).count(),
                itens.stream().filter(i -> i.nivelAditivo() != NivelAlertaAditivo.NORMAL).count(),
                itens.stream().filter(RadarItem::semFiscal).count(),
                itens.size());
    }
}
