package br.com.aetos.sig.executivo;

import br.com.aetos.sig.IntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Simulador: matematica sobre dados reais do municipio e, principalmente, NENHUMA escrita no banco principal. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class SimuladorApiIntegrationTest extends IntegrationTestBase {

    private static final LocalDate NOV = LocalDate.of(2026, 11, 1);
    private static final List<String> TABELAS_REAIS = List.of("lrf_apuracao_mensal", "folha_mensal_resumo",
            "fiscal_receita_fonte", "fiscal_caixa_saldo", "fiscal_caixa_obrigacao", "fiscal_execucao_secretaria",
            "fiscal_minimo_constitucional", "fiscal_folha_secretaria", "fiscal_folha_vinculo", "tenant",
            "simulacao_cenario", "auditoria_log", "contrato", "processo", "licitacao", "licitacao_etapa");

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("email", "financas@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    /** RCL 100 mi, pessoal 50 mi (50%), folha com 22% de encargos, receita 10 mi/mes, caixa livre 30 mi - 12 mi a pagar. */
    @BeforeEach
    void semear() {
        var db = adminJdbc();
        UUID edu = br.com.aetos.sig.fiscal.FiscalTestDados.secretaria(db, TENANT_A, "EDU", "Educação");
        db.update("INSERT INTO lrf_apuracao_mensal (tenant_id, competencia, rcl_12m, despesa_pessoal_12m, fonte) VALUES (?, ?, 100000000.00, 50000000.00, 'teste')", TENANT_A, NOV);
        db.update("INSERT INTO fiscal_folha_secretaria (tenant_id, competencia, secretaria_id, servidores, bruto, encargos, liquido, bruto_mes_anterior) VALUES (?, ?, ?, 100, 10000000, 2200000, 8000000, 10000000)", TENANT_A, NOV, edu);
        db.update("INSERT INTO fiscal_receita_fonte (tenant_id, competencia, fonte, previsao_anual, meta_mes, arrecadado_mes, acumulado, acumulado_ano_anterior) VALUES (?, ?, 'ISS', 120000000, 10000000, 10000000, 100000000, 90000000)", TENANT_A, NOV);
        db.update("INSERT INTO fiscal_caixa_saldo (tenant_id, competencia, origem, vinculado, saldo) VALUES (?, ?, 'Livre', false, 30000000)", TENANT_A, NOV);
        db.update("INSERT INTO fiscal_caixa_saldo (tenant_id, competencia, origem, vinculado, saldo) VALUES (?, ?, 'Convenios', true, 10000000)", TENANT_A, NOV);
        db.update("INSERT INTO fiscal_caixa_obrigacao (tenant_id, competencia, obrigacoes_a_pagar) VALUES (?, ?, 12000000)", TENANT_A, NOV);
        db.update("INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct, aplicado_pct) VALUES (?, ?, 'Ensino', 'CF, art. 212', 25, 22)", TENANT_A, NOV);
        // o outro municipio tem uma situacao completamente diferente
        db.update("INSERT INTO lrf_apuracao_mensal (tenant_id, competencia, rcl_12m, despesa_pessoal_12m, fonte) VALUES (?, ?, 200000000.00, 60000000.00, 'teste')", TENANT_B, NOV);
    }

    private Map<String, String> fotografia() {
        Map<String, String> f = new LinkedHashMap<>();
        for (String t : TABELAS_REAIS) {
            f.put(t, adminJdbc().queryForObject("SELECT count(*) || ':' || coalesce(md5(string_agg(x::text, '|' ORDER BY x::text)), '-') FROM " + t + " x", String.class));
        }
        return f;
    }

    private static String premissas(String reajuste, int novos, String salario, String queda) {
        return "{\"reajusteSalarialPct\":" + reajuste + ",\"novosServidores\":" + novos + ",\"salarioMedioNovos\":" + salario
                + ",\"quedaArrecadacaoPct\":" + queda + "}";
    }

    @Test
    @DisplayName("sem premissas o cenario e igual a base real (50% = alerta), marcado como simulado")
    void semPremissas() throws Exception {
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content("{}").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.simulado").value(true))
                .andExpect(jsonPath("$.pessoal.percentualBase").value(50.0))
                .andExpect(jsonPath("$.pessoal.percentualCenario").value(50.0))
                .andExpect(jsonPath("$.pessoal.nivelBase").value("ALERTA"))
                .andExpect(jsonPath("$.pessoal.variacaoPp").value(0.0))
                .andExpect(jsonPath("$.pessoal.limitePct").value(54.0))
                .andExpect(jsonPath("$.pessoal.reajusteMaximoLegalPct").value(8.0))
                .andExpect(jsonPath("$.pessoal.reajusteMaximoPrudencialPct").value(2.6))
                .andExpect(jsonPath("$.caixa.disponibilidadeAtual").value(18000000.0))
                .andExpect(jsonPath("$.caixa.mesDeRuptura").doesNotExist());
    }

    @Test
    @DisplayName("reajuste de 5% na folha: 50% -> 52,5% (prudencial), folga de R$ 1,5 mi ate o limite")
    void reajuste() throws Exception {
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content(premissas("5", 0, "0", "0"))
                        .with(token(TENANT_A, "FINANCEIRO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pessoal.impactoReajuste").value(2500000.0))
                .andExpect(jsonPath("$.pessoal.despesaCenario").value(52500000.0))
                .andExpect(jsonPath("$.pessoal.percentualCenario").value(52.5))
                .andExpect(jsonPath("$.pessoal.nivelCenario").value("PRUDENCIAL"))
                .andExpect(jsonPath("$.pessoal.folgaCenario").value(1500000.0))
                .andExpect(jsonPath("$.alertas").isNotEmpty());
    }

    @Test
    @DisplayName("100 novos servidores a R$ 3.000 (+22% de encargos da folha) por 12 meses: R$ 4,5 mi -> 54,5% estoura o limite")
    void contratacoes() throws Exception {
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content(premissas("0", 100, "3000", "0"))
                        .with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.pessoal.custoNovosServidores").value(4392000.0))
                .andExpect(jsonPath("$.pessoal.percentualCenario").value(54.39))
                .andExpect(jsonPath("$.pessoal.nivelCenario").value("EXCEDIDO"))
                .andExpect(jsonPath("$.veredito").value(org.hamcrest.Matchers.not("OK")));
    }

    @Test
    @DisplayName("queda de 10% na arrecadacao encolhe a RCL: 50/90 = 55,56% (excedido) e o minimo de ensino sobe")
    void quedaDeArrecadacao() throws Exception {
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content(premissas("0", 0, "0", "10"))
                        .with(token(TENANT_A, "CONTROLE_INTERNO")))
                .andExpect(jsonPath("$.pessoal.rclCenario").value(90000000.0))
                .andExpect(jsonPath("$.pessoal.percentualCenario").value(55.56))
                .andExpect(jsonPath("$.pessoal.nivelCenario").value("EXCEDIDO"))
                .andExpect(jsonPath("$.minimos", hasSize(1)))
                .andExpect(jsonPath("$.minimos[0].aplicadoAntesPct").value(22.0))
                .andExpect(jsonPath("$.minimos[0].aplicadoDepoisPct").value(24.44));
    }

    @Test
    @DisplayName("caixa projetado: queda de 25% (R$ 2,5 mi/mes) consome a disponibilidade de R$ 18 mi no 8o mes")
    void caixa() throws Exception {
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quedaArrecadacaoPct\":25,\"horizonteMeses\":12}").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.caixa.perdaReceitaMensal").value(2500000.0))
                .andExpect(jsonPath("$.caixa.impactoMensal").value(2500000.0))
                .andExpect(jsonPath("$.caixa.serie", hasSize(12)))
                .andExpect(jsonPath("$.caixa.mesDeRuptura").value(8));
    }

    @Test
    @DisplayName("NAO POLUI o banco: simular (varios cenarios) deixa todas as tabelas reais byte a byte iguais")
    void simularNaoEscreve() throws Exception {
        var antes = fotografia();
        for (String corpo : List.of("{}", premissas("5", 0, "0", "0"), premissas("0", 100, "3000", "10"), premissas("30", 5000, "9000", "90"))) {
            mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content(corpo).with(token(TENANT_A, "PREFEITO")))
                    .andExpect(status().isOk());
        }
        assertThat(fotografia()).isEqualTo(antes);
        // e os numeros reais continuam os de antes do "e se"
        assertThat(adminJdbc().queryForObject("SELECT despesa_pessoal_12m FROM lrf_apuracao_mensal WHERE tenant_id = ?", java.math.BigDecimal.class, TENANT_A))
                .isEqualByComparingTo("50000000.00");
    }

    @Test
    @DisplayName("salvar grava SO em simulacao_cenario (recalculando no servidor); o resto do banco nao muda")
    void salvarEscreveSoOCenario() throws Exception {
        var antes = fotografia();
        mvc.perform(post("/api/v1/simulador/cenarios").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"Reajuste 5%\",\"premissas\":" + premissas("5", 0, "0", "0") + "}").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nome").value("Reajuste 5%"))
                .andExpect(jsonPath("$.resumo.percentualCenario").value(52.5))
                .andExpect(jsonPath("$.resumo.nivelCenario").value("PRUDENCIAL"));
        var depois = fotografia();
        for (String t : TABELAS_REAIS) {
            if (t.equals("simulacao_cenario")) {
                assertThat(depois.get(t)).as(t).isNotEqualTo(antes.get(t));
            } else {
                assertThat(depois.get(t)).as(t).isEqualTo(antes.get(t));
            }
        }
        mvc.perform(get("/api/v1/simulador/cenarios").with(token(TENANT_A, "CONTROLE_INTERNO")))
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].nome").value("Reajuste 5%"));
    }

    @Test
    @DisplayName("isolamento: cada municipio simula sobre os proprios numeros e nao ve os cenarios do outro")
    void isolamento() throws Exception {
        mvc.perform(post("/api/v1/simulador/cenarios").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"A\",\"premissas\":{}}").with(token(TENANT_A, "PREFEITO"))).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content("{}").with(token(TENANT_B, "PREFEITO")))
                .andExpect(jsonPath("$.pessoal.percentualBase").value(30.0));
        mvc.perform(get("/api/v1/simulador/cenarios").with(token(TENANT_B, "PREFEITO"))).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    @DisplayName("sem apuracao da LRF: 404; papeis: SECRETARIO/FISCAL 403, sem login 401; premissa absurda 400")
    void bordas() throws Exception {
        adminJdbc().update("DELETE FROM lrf_apuracao_mensal WHERE tenant_id = ?", TENANT_A);
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content("{}").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content("{}").with(token(TENANT_A, "SECRETARIO")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content("{}").with(token(TENANT_A, "FISCAL")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/simulador/cenario").contentType(MediaType.APPLICATION_JSON).content(premissas("0", 0, "0", "95"))
                        .with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isBadRequest());
    }
}
