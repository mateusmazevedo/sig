package br.com.aetos.sig.contrato;

import br.com.aetos.sig.contrato.ContratoDto.FaixaVencimento;
import br.com.aetos.sig.contrato.ContratoDto.PrioridadeRadar;
import br.com.aetos.sig.contrato.ContratoDto.RadarItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Regras puras do radar: quem entra, por que e com que prioridade. */
class RadarContratosTest {

    private static final LocalDate HOJE = LocalDate.of(2026, 11, 20);

    /** Contrato vigente, sem alertas: vence em 200 dias, com fiscal, 0% do limite de 25% usado. */
    private static Contrato base() {
        Contrato c = new Contrato();
        c.setId(UUID.randomUUID());
        c.setNumero("0001");
        c.setAno((short) 2026);
        c.setObjeto("Servicos");
        c.setSecretariaNome("Saude");
        c.setFornecedorRazaoSocial("Fornecedor");
        c.setValorInicial(new BigDecimal("1000000.00"));
        c.setValorAtual(new BigDecimal("1000000.00"));
        c.setAcrescimoAcumulado(BigDecimal.ZERO);
        c.setLimiteAcrescimoPct(new BigDecimal("25"));
        c.setVigenciaFimAtual(HOJE.plusDays(200));
        c.setStatus(Contrato.Status.VIGENTE);
        c.setFiscalUsuario("fiscal@x.gov.br");
        return c;
    }

    private static RadarItem item(Contrato c) {
        return RadarContratos.classificar(c, HOJE).orElseThrow();
    }

    @Test
    @DisplayName("contrato saudavel (longe do fim, aditivos baixos, com fiscal) nao entra no radar")
    void saudavelNaoEntra() {
        assertThat(RadarContratos.classificar(base(), HOJE)).isEmpty();
    }

    @Test
    @DisplayName("so contrato VIGENTE entra: encerrado/rescindido/rascunho ficam de fora, mesmo vencendo")
    void soVigente() {
        for (Contrato.Status s : List.of(Contrato.Status.ENCERRADO, Contrato.Status.RESCINDIDO, Contrato.Status.RASCUNHO, Contrato.Status.SUSPENSO)) {
            Contrato c = base();
            c.setStatus(s);
            c.setVigenciaFimAtual(HOJE.plusDays(5));
            assertThat(RadarContratos.classificar(c, HOJE)).as(s.name()).isEmpty();
        }
    }

    @Test
    @DisplayName("faixas de vencimento: 30, 60 e 90 dias (limites inclusivos) e vencido")
    void faixas() {
        int[][] casos = {{0, 0}, {30, 0}, {31, 1}, {60, 1}, {61, 2}, {90, 2}};
        FaixaVencimento[] esperadas = {FaixaVencimento.ATE_30, FaixaVencimento.ATE_30, FaixaVencimento.ATE_60, FaixaVencimento.ATE_60,
                FaixaVencimento.ATE_90, FaixaVencimento.ATE_90};
        for (int i = 0; i < casos.length; i++) {
            Contrato c = base();
            c.setVigenciaFimAtual(HOJE.plusDays(casos[i][0]));
            assertThat(item(c).faixa()).as("%d dias", casos[i][0]).isEqualTo(esperadas[i]);
        }
        Contrato vencido = base();
        vencido.setVigenciaFimAtual(HOJE.minusDays(3));
        assertThat(item(vencido).faixa()).isEqualTo(FaixaVencimento.VENCIDO);
        assertThat(item(vencido).motivos().get(0)).contains("encerrada há 3 dias");
        Contrato fora = base();
        fora.setVigenciaFimAtual(HOJE.plusDays(91));
        assertThat(RadarContratos.classificar(fora, HOJE)).isEmpty();
    }

    @Test
    @DisplayName("prioridade: ate 30 dias e vencido sao CRITICA; ate 60 e ALTA; ate 90 e MEDIA")
    void prioridadePorVencimento() {
        Contrato a = base(); a.setVigenciaFimAtual(HOJE.plusDays(12));
        Contrato b = base(); b.setVigenciaFimAtual(HOJE.plusDays(45));
        Contrato c = base(); c.setVigenciaFimAtual(HOJE.plusDays(80));
        Contrato d = base(); d.setVigenciaFimAtual(HOJE.minusDays(1));
        assertThat(item(a).prioridade()).isEqualTo(PrioridadeRadar.CRITICA);
        assertThat(item(b).prioridade()).isEqualTo(PrioridadeRadar.ALTA);
        assertThat(item(c).prioridade()).isEqualTo(PrioridadeRadar.MEDIA);
        assertThat(item(d).prioridade()).isEqualTo(PrioridadeRadar.CRITICA);
        assertThat(item(a).motivos()).containsExactly("Vence em 12 dias");
    }

    @Test
    @DisplayName("aditivos: 80% do limite = ATENCAO (ALTA); 92% = CRITICO (CRITICA); 100% = ESGOTADO; mostra o % usado")
    void aditivosPertoDoLimite() {
        Contrato atencao = base(); atencao.setAcrescimoAcumulado(new BigDecimal("200000.00"));    // 80% de 250.000
        Contrato critico = base(); critico.setAcrescimoAcumulado(new BigDecimal("230000.00"));    // 92%
        Contrato esgotado = base(); esgotado.setAcrescimoAcumulado(new BigDecimal("250000.00"));  // 100%
        assertThat(item(atencao).prioridade()).isEqualTo(PrioridadeRadar.ALTA);
        assertThat(item(atencao).usoLimiteAditivoPct()).isEqualByComparingTo("80.0");
        assertThat(item(atencao).motivos().get(0)).contains("Aditivos em 80% do limite legal de 25%");
        assertThat(item(critico).prioridade()).isEqualTo(PrioridadeRadar.CRITICA);
        assertThat(item(esgotado).prioridade()).isEqualTo(PrioridadeRadar.CRITICA);
        assertThat(item(esgotado).motivos().get(0)).contains("esgotado");
        Contrato normal = base(); normal.setAcrescimoAcumulado(new BigDecimal("199000.00"));      // 79,6%
        assertThat(RadarContratos.classificar(normal, HOJE)).isEmpty();
    }

    @Test
    @DisplayName("sem fiscal (nulo ou em branco) entra como ALTA; reforma usa o limite de 50% do proprio contrato")
    void semFiscalELimiteDe50() {
        Contrato nulo = base(); nulo.setFiscalUsuario(null);
        Contrato branco = base(); branco.setFiscalUsuario("  ");
        assertThat(item(nulo).semFiscal()).isTrue();
        assertThat(item(nulo).prioridade()).isEqualTo(PrioridadeRadar.ALTA);
        assertThat(item(branco).motivos()).containsExactly("Sem fiscal designado");

        Contrato reforma = base();
        reforma.setLimiteAcrescimoPct(new BigDecimal("50"));
        reforma.setAcrescimoAcumulado(new BigDecimal("300000.00"));   // 60% do limite de 50%: ainda normal
        assertThat(RadarContratos.classificar(reforma, HOJE)).isEmpty();
        reforma.setAcrescimoAcumulado(new BigDecimal("450000.00"));   // 90%: atencao
        assertThat(item(reforma).motivos().get(0)).contains("limite legal de 50%");
    }

    @Test
    @DisplayName("motivos se somam e a ordenacao poe o mais urgente primeiro; o resumo conta cada situacao")
    void motivosOrdenacaoEResumo() {
        Contrato multiplo = base();
        multiplo.setVigenciaFimAtual(HOJE.plusDays(10));
        multiplo.setFiscalUsuario(null);
        multiplo.setAcrescimoAcumulado(new BigDecimal("240000.00"));
        RadarItem m = item(multiplo);
        assertThat(m.motivos()).hasSize(3);

        Contrato longe = base(); longe.setVigenciaFimAtual(HOJE.plusDays(85));
        Contrato perto = base(); perto.setVigenciaFimAtual(HOJE.plusDays(5)); perto.setValorAtual(new BigDecimal("10.00"));
        Contrato pertoCaro = base(); pertoCaro.setVigenciaFimAtual(HOJE.plusDays(5)); pertoCaro.setValorAtual(new BigDecimal("9000000.00"));
        List<RadarItem> itens = List.of(item(longe), item(perto), item(pertoCaro), m).stream()
                .sorted(RadarContratos.MAIS_URGENTE_PRIMEIRO).toList();
        assertThat(itens.get(0).diasParaVencer()).isEqualTo(5);
        assertThat(itens.get(0).valorAtual()).isEqualByComparingTo("9000000.00");   // empate de prazo: maior valor primeiro
        assertThat(itens.get(itens.size() - 1).prioridade()).isEqualTo(PrioridadeRadar.MEDIA);

        var resumo = RadarContratos.resumir(itens);
        assertThat(resumo.total()).isEqualTo(4);
        assertThat(resumo.ate30Dias()).isEqualTo(3);
        assertThat(resumo.ate90Dias()).isEqualTo(4);
        assertThat(resumo.semFiscal()).isEqualTo(1);
        assertThat(resumo.aditivosNoLimite()).isEqualTo(1);
    }
}
