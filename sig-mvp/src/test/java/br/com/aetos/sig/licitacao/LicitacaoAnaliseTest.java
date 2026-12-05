package br.com.aetos.sig.licitacao;

import br.com.aetos.sig.licitacao.LicitacaoAnalise.Passagem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LicitacaoAnaliseTest {

    private static final Instant AGORA = Instant.parse("2026-12-01T12:00:00Z");

    private static Passagem passagem(EtapaLicitacao e, int dias) {
        return new Passagem(e, AGORA.minus(Duration.ofDays(100)), AGORA.minus(Duration.ofDays(100)).plus(Duration.ofDays(dias)));
    }

    @Test
    @DisplayName("media por etapa so conta passagens encerradas, com 1 casa decimal e o numero de amostras")
    void media() {
        var m = LicitacaoAnalise.mediaPorEtapa(List.of(
                passagem(EtapaLicitacao.PARECER_JURIDICO, 4), passagem(EtapaLicitacao.PARECER_JURIDICO, 7),
                passagem(EtapaLicitacao.PARECER_JURIDICO, 8), passagem(EtapaLicitacao.ETP, 10),
                new Passagem(EtapaLicitacao.ETP, AGORA.minus(Duration.ofDays(90)), null)));   // aberta: nao entra
        assertThat(m.get(EtapaLicitacao.PARECER_JURIDICO).dias()).isEqualByComparingTo("6.3");
        assertThat(m.get(EtapaLicitacao.PARECER_JURIDICO).amostras()).isEqualTo(3);
        assertThat(m.get(EtapaLicitacao.ETP).amostras()).isEqualTo(1);
        assertThat(m).doesNotContainKey(EtapaLicitacao.EDITAL);
    }

    @Test
    @DisplayName("limite: media x 1,5 (arredondada para cima) com 3+ amostras; senao o prazo padrao da etapa")
    void limite() {
        var tres = LicitacaoAnalise.mediaPorEtapa(List.of(passagem(EtapaLicitacao.PARECER_JURIDICO, 6),
                passagem(EtapaLicitacao.PARECER_JURIDICO, 6), passagem(EtapaLicitacao.PARECER_JURIDICO, 6)));
        assertThat(LicitacaoAnalise.limiteDias(EtapaLicitacao.PARECER_JURIDICO, tres.get(EtapaLicitacao.PARECER_JURIDICO))).isEqualTo(9);

        var duas = LicitacaoAnalise.mediaPorEtapa(List.of(passagem(EtapaLicitacao.PARECER_JURIDICO, 30), passagem(EtapaLicitacao.PARECER_JURIDICO, 30)));
        assertThat(LicitacaoAnalise.limiteDias(EtapaLicitacao.PARECER_JURIDICO, duas.get(EtapaLicitacao.PARECER_JURIDICO)))
                .as("poucas amostras: vale o padrao").isEqualTo(EtapaLicitacao.PARECER_JURIDICO.slaDias());
        assertThat(LicitacaoAnalise.limiteDias(EtapaLicitacao.EDITAL, null)).isEqualTo(8);
    }

    @Test
    @DisplayName("travada e ESTRITAMENTE acima do limite; a mensagem diz a etapa, ha quantos dias e o normal")
    void avaliar() {
        var no = LicitacaoAnalise.avaliar(EtapaLicitacao.PARECER_JURIDICO, AGORA.minus(Duration.ofDays(7)), AGORA, null);
        assertThat(no.travada()).as("exatamente no prazo de 7 dias").isFalse();
        assertThat(no.mensagem()).isEqualTo("Em Parecer Jurídico há 7 dias");

        var travada = LicitacaoAnalise.avaliar(EtapaLicitacao.PARECER_JURIDICO, AGORA.minus(Duration.ofDays(26)), AGORA, null);
        assertThat(travada.travada()).isTrue();
        assertThat(travada.diasNaEtapa()).isEqualTo(26);
        assertThat(travada.mensagem()).isEqualTo("Travado em Parecer Jurídico há 26 dias (o normal é até 7)");

        assertThat(LicitacaoAnalise.avaliar(EtapaLicitacao.DFD, AGORA.plus(Duration.ofDays(1)), AGORA, null).diasNaEtapa())
                .as("relogio adiantado nao gera dias negativos").isZero();
    }

    @Test
    @DisplayName("gargalos: a etapa que mais trava primeiro; empate pelo pior atraso; etapa sem travada some")
    void gargalos() {
        Map<EtapaLicitacao, List<Long>> m = new EnumMap<>(EtapaLicitacao.class);
        m.put(EtapaLicitacao.PARECER_JURIDICO, List.of(26L, 12L));
        m.put(EtapaLicitacao.ETP, List.of(40L));
        m.put(EtapaLicitacao.EDITAL, List.of());
        m.put(EtapaLicitacao.JULGAMENTO, List.of(15L, 11L));

        var g = LicitacaoAnalise.gargalos(m);
        assertThat(g).extracting(LicitacaoAnalise.Gargalo::etapa)
                .containsExactly(EtapaLicitacao.PARECER_JURIDICO, EtapaLicitacao.JULGAMENTO, EtapaLicitacao.ETP);
        assertThat(g.get(0).mensagem()).isEqualTo("2 compras travadas em Parecer Jurídico (a pior há 26 dias)");
        assertThat(g.get(2).mensagem()).startsWith("1 compra travada em ETP");
    }

    @Test
    @DisplayName("as etapas seguem a ordem da Lei 14.133 e a homologacao e a ultima")
    void ordem() {
        assertThat(EtapaLicitacao.values()).extracting(Enum::name).containsExactly("DFD", "ETP", "TERMO_REFERENCIA",
                "PARECER_JURIDICO", "EDITAL", "JULGAMENTO", "HOMOLOGACAO");
        assertThat(EtapaLicitacao.DFD.proxima()).isEqualTo(EtapaLicitacao.ETP);
        assertThat(EtapaLicitacao.HOMOLOGACAO.proxima()).isNull();
    }
}
