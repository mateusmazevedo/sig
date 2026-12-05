package br.com.aetos.sig.licitacao;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A conta do ciclo de compras, sem banco: tempo medio por etapa (so etapas ja encerradas) e gargalos.
 *
 * Uma compra esta TRAVADA quando passa da referencia da etapa atual: com historico suficiente (ao menos
 * {@link #AMOSTRAS_MINIMAS} passagens encerradas) a referencia e a media do proprio municipio x
 * {@link #TOLERANCIA}; sem historico, o prazo padrao da etapa ({@link EtapaLicitacao#slaDias()}). Estritamente acima.
 */
public final class LicitacaoAnalise {

    static final int AMOSTRAS_MINIMAS = 3;
    static final BigDecimal TOLERANCIA = new BigDecimal("1.5");
    private static final double SEGUNDOS_POR_DIA = 86_400.0;

    private LicitacaoAnalise() {}

    /** Uma passagem por uma etapa; {@code saiu} nulo = ainda la. */
    public record Passagem(EtapaLicitacao etapa, Instant entrou, Instant saiu) {}

    /** Media de dias das passagens encerradas de uma etapa e quantas amostras a sustentam. */
    public record Media(EtapaLicitacao etapa, BigDecimal dias, int amostras) {}

    /** Situacao de uma compra em andamento na etapa atual. */
    public record Situacao(long diasNaEtapa, int limiteDias, boolean travada, String mensagem) {}

    public record Gargalo(EtapaLicitacao etapa, int travadas, long piorDias, String mensagem) {}

    /** Media por etapa so das passagens encerradas; etapa sem nenhuma nao aparece. */
    public static Map<EtapaLicitacao, Media> mediaPorEtapa(List<Passagem> passagens) {
        Map<EtapaLicitacao, List<Double>> dias = new EnumMap<>(EtapaLicitacao.class);
        for (Passagem p : passagens) {
            if (p.saiu() == null) continue;
            dias.computeIfAbsent(p.etapa(), e -> new ArrayList<>())
                    .add(Duration.between(p.entrou(), p.saiu()).getSeconds() / SEGUNDOS_POR_DIA);
        }
        Map<EtapaLicitacao, Media> out = new EnumMap<>(EtapaLicitacao.class);
        dias.forEach((etapa, lista) -> {
            double media = lista.stream().mapToDouble(Double::doubleValue).average().orElse(0);
            out.put(etapa, new Media(etapa, BigDecimal.valueOf(media).setScale(1, RoundingMode.HALF_UP), lista.size()));
        });
        return out;
    }

    /** Dias que valem como limite da etapa: media x tolerancia (com amostras suficientes) ou o prazo padrao. */
    public static int limiteDias(EtapaLicitacao etapa, Media media) {
        if (media != null && media.amostras() >= AMOSTRAS_MINIMAS) {
            return media.dias().multiply(TOLERANCIA).setScale(0, RoundingMode.CEILING).intValue();
        }
        return etapa.slaDias();
    }

    public static Situacao avaliar(EtapaLicitacao etapa, Instant entrou, Instant agora, Media media) {
        long dias = Math.max(0, Duration.between(entrou, agora).toDays());
        int limite = limiteDias(etapa, media);
        boolean travada = dias > limite;
        String msg = travada
                ? "Travado em " + etapa.rotulo() + " há " + dias + (dias == 1 ? " dia" : " dias") + " (o normal é até " + limite + ")"
                : "Em " + etapa.rotulo() + " há " + dias + (dias == 1 ? " dia" : " dias");
        return new Situacao(dias, limite, travada, msg);
    }

    /** Etapas com compras travadas, da que mais trava para a que menos (empate: a de pior atraso). */
    public static List<Gargalo> gargalos(Map<EtapaLicitacao, List<Long>> travadasPorEtapa) {
        List<Gargalo> out = new ArrayList<>();
        travadasPorEtapa.forEach((etapa, dias) -> {
            if (dias.isEmpty()) return;
            long pior = dias.stream().mapToLong(Long::longValue).max().orElse(0);
            out.add(new Gargalo(etapa, dias.size(), pior,
                    dias.size() + (dias.size() == 1 ? " compra travada em " : " compras travadas em ") + etapa.rotulo()
                            + " (a pior há " + pior + " dias)"));
        });
        out.sort(Comparator.comparingInt(Gargalo::travadas).reversed().thenComparing(Comparator.comparingLong(Gargalo::piorDias).reversed()));
        return out;
    }
}
