package br.com.aetos.sig.executivo;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.fiscal.FiscalTestDados;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Termometro fiscal, Radar de Contratos e Briefing Executivo: papeis, escopo por secretaria e isolamento entre municipios. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class QuickWinsApiIntegrationTest extends IntegrationTestBase {

    private static final LocalDate HOJE = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor token(UUID tenant, UUID secretaria, String... papeis) {
        return jwt().jwt(j -> {
                    j.claim("email", "gestor@teste.gov.br").claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString());
                    if (secretaria != null) j.claim("secretaria_id", secretaria.toString());
                })
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return token(tenant, null, papeis);
    }

    /** Seis apuracoes mensais (RCL 100 mi) subindo 0,5 p.p. por mes e terminando em {@code fim}% no mes passado. */
    private void apuracoes(UUID tenant, double fim) {
        LocalDate ultimo = HOJE.withDayOfMonth(1).minusMonths(1);
        for (int i = 0; i < 6; i++) {
            double pct = fim - 0.5 * (5 - i);
            adminJdbc().update("INSERT INTO lrf_apuracao_mensal (tenant_id, competencia, rcl_12m, despesa_pessoal_12m, fonte) VALUES (?, ?, 100000000, ?, 'teste')",
                    tenant, ultimo.minusMonths(5 - i), java.math.BigDecimal.valueOf(pct * 1_000_000).setScale(2, java.math.RoundingMode.HALF_UP));
        }
    }

    private UUID contrato(UUID tenant, String numero, String secretariaCodigo, String secretariaNome, int diasParaVencer, String fiscal,
                          String acrescimo) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO contrato (id, tenant_id, numero, ano, modalidade, objeto, tipo_objeto, mao_de_obra_dedicada,
                    secretaria_codigo, secretaria_nome, fornecedor_cnpj, fornecedor_razao_social, valor_inicial, valor_atual,
                    acrescimo_acumulado, limite_acrescimo_pct, data_assinatura, vigencia_inicio, vigencia_fim_original,
                    vigencia_fim_atual, fiscal_usuario)
                VALUES (?, ?, ?, 2026, 'PREGAO', ?, 'SERVICO_CONTINUO', false, ?, ?, '11222333000181', ?, 1000000, 1000000,
                    ?::numeric, 25, ?, ?, ?, ?, ?)""",
                id, tenant, numero, "Objeto " + numero, secretariaCodigo, secretariaNome, "Fornecedor " + numero, acrescimo,
                HOJE.minusYears(1), HOJE.minusYears(1), HOJE.plusDays(diasParaVencer), HOJE.plusDays(diasParaVencer), fiscal);
        return id;
    }

    // ------------------------------------------------------------------ termometro fiscal

    @Test
    @DisplayName("projecao-fiscal: tendencia da LRF e o quanto falta nos minimos, em mensagens claras")
    void projecaoFiscal() throws Exception {
        apuracoes(TENANT_A, 49.5);
        LocalDate comp = HOJE.withDayOfMonth(1);
        adminJdbc().update("INSERT INTO fiscal_receita_fonte (tenant_id, competencia, fonte, previsao_anual, meta_mes, arrecadado_mes, acumulado, acumulado_ano_anterior) VALUES (?, ?, 'ISS', 100000000, 1, 1, 1, 1)", TENANT_A, comp);
        adminJdbc().update("INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct, aplicado_pct) VALUES (?, ?, 'Educação', 'CF, art. 212', 25, 21)", TENANT_A, comp);
        adminJdbc().update("INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct, aplicado_pct) VALUES (?, ?, 'Saúde', 'LC 141', 15, 17)", TENANT_A, comp);

        mvc.perform(get("/api/v1/executivo/projecao-fiscal").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pessoal.percentualAtual").value(49.5))
                .andExpect(jsonPath("$.pessoal.risco").value("CRITICO"))
                .andExpect(jsonPath("$.pessoal.prudencial.meses").value(4))
                .andExpect(jsonPath("$.pessoal.mesesAnalisados").value(6))
                .andExpect(jsonPath("$.pessoal.mensagem").value(org.hamcrest.Matchers.containsString("rompimento do limite prudencial")))
                .andExpect(jsonPath("$.minimos", hasSize(2)))
                .andExpect(jsonPath("$.minimos[?(@.area=='Educação')].valorAAplicar").value(org.hamcrest.Matchers.contains(4000000.0)))
                .andExpect(jsonPath("$.minimos[?(@.area=='Educação')].situacao").value(org.hamcrest.Matchers.contains("A_CUMPRIR")))
                .andExpect(jsonPath("$.minimos[?(@.area=='Saúde')].situacao").value(org.hamcrest.Matchers.contains("CUMPRIDO")))
                .andExpect(jsonPath("$.baseEstimada").value(true));
    }

    @Test
    @DisplayName("projecao-fiscal: municipio sem dados responde 200 vazio; outro municipio nunca ve a serie do primeiro")
    void projecaoVaziaEIsolada() throws Exception {
        apuracoes(TENANT_A, 49.5);
        mvc.perform(get("/api/v1/executivo/projecao-fiscal").with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pessoal").doesNotExist())
                .andExpect(jsonPath("$.minimos", hasSize(0)));
    }

    @Test
    @DisplayName("projecao-fiscal: SECRETARIO ve a LRF mas nao os minimos (sao do municipio); papel fora da lista e 403")
    void projecaoEscopoEPapeis() throws Exception {
        apuracoes(TENANT_A, 45);
        UUID edu = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "SEDUC", "Educação");
        adminJdbc().update("INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct, aplicado_pct) VALUES (?, ?, 'Educação', 'CF', 25, 21)",
                TENANT_A, HOJE.withDayOfMonth(1));
        mvc.perform(get("/api/v1/executivo/projecao-fiscal").with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pessoal.percentualAtual").value(45.0))
                .andExpect(jsonPath("$.minimos", hasSize(0)));
        mvc.perform(get("/api/v1/executivo/projecao-fiscal").with(token(TENANT_A, "FISCAL"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/executivo/projecao-fiscal")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ radar de contratos

    @Test
    @DisplayName("radar: consolida vencimentos, aditivos no limite e contratos sem fiscal, do mais urgente ao menos")
    void radarConsolida() throws Exception {
        contrato(TENANT_A, "A-10dias", "SEMAU", "Meio Ambiente", 10, "fiscal@x", "0");
        contrato(TENANT_A, "B-70dias", "SEMAU", "Meio Ambiente", 70, "fiscal@x", "0");
        contrato(TENANT_A, "C-aditivo", "SEMAD", "Administração", 300, "fiscal@x", "240000");   // 96% do limite
        contrato(TENANT_A, "D-semfiscal", "SEMAD", "Administração", 300, null, "0");
        contrato(TENANT_A, "E-saudavel", "SEMAD", "Administração", 300, "fiscal@x", "0");
        contrato(TENANT_B, "OUTRO-MUNICIPIO", "SEMAU", "Meio Ambiente", 5, null, "0");

        mvc.perform(get("/api/v1/contratos/radar").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resumo.total").value(4))
                .andExpect(jsonPath("$.resumo.ate30Dias").value(1))
                .andExpect(jsonPath("$.resumo.ate90Dias").value(2))
                .andExpect(jsonPath("$.resumo.aditivosNoLimite").value(1))
                .andExpect(jsonPath("$.resumo.semFiscal").value(1))
                .andExpect(jsonPath("$.itens", hasSize(4)))
                .andExpect(jsonPath("$.itens[0].numero").value("A-10dias"))          // CRITICA e o prazo mais curto
                .andExpect(jsonPath("$.itens[0].prioridade").value("CRITICA"))
                .andExpect(jsonPath("$.itens[0].processoId").doesNotExist())
                .andExpect(jsonPath("$.itens[?(@.numero=='E-saudavel')]").isEmpty())
                .andExpect(jsonPath("$.itens[?(@.numero=='OUTRO-MUNICIPIO')]").isEmpty());
    }

    @Test
    @DisplayName("radar: SECRETARIO ve so os contratos da propria secretaria; papel sem leitura de contratos e 403")
    void radarEscopoPorSecretaria() throws Exception {
        UUID amb = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "SEMAU", "Meio Ambiente");
        contrato(TENANT_A, "AMB-1", "SEMAU", "Meio Ambiente", 10, "f@x", "0");
        contrato(TENANT_A, "ADM-1", "SEMAD", "Administração", 10, "f@x", "0");
        mvc.perform(get("/api/v1/contratos/radar").with(token(TENANT_A, amb, "SECRETARIO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resumo.total").value(1))
                .andExpect(jsonPath("$.itens[0].numero").value("AMB-1"));
        mvc.perform(get("/api/v1/contratos/radar").with(token(TENANT_A, "FINANCEIRO"))).andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------------ briefing

    private static String texto(byte[] pdf) throws Exception {
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        PdfReader leitor = new PdfReader(pdf);
        PdfTextExtractor extrator = new PdfTextExtractor(leitor);
        StringBuilder sb = new StringBuilder();
        for (int p = 1; p <= leitor.getNumberOfPages(); p++) sb.append(extrator.getTextFromPage(p)).append('\n');
        leitor.close();
        return sb.toString();
    }

    @Test
    @DisplayName("briefing: PDF com riscos, radar, arrecadacao e execucao do municipio; nada do outro; SECRETARIO nao baixa")
    void briefingEmPdf() throws Exception {
        apuracoes(TENANT_A, 49.5);
        FiscalTestDados.semear(adminJdbc(), TENANT_A, HOJE.withDayOfMonth(1), 100);
        FiscalTestDados.semear(adminJdbc(), TENANT_B, HOJE.withDayOfMonth(1), 777);
        contrato(TENANT_A, "BR-1", "SEMAU", "Meio Ambiente", 12, null, "0");
        contrato(TENANT_B, "SECRETO-B", "SEMAU", "Meio Ambiente", 12, null, "0");

        var resposta = mvc.perform(get("/api/v1/executivo/briefing/exportar").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Disposition", org.hamcrest.Matchers.containsString("briefing-executivo-")))
                .andReturn().getResponse().getContentAsByteArray();
        String t = texto(resposta);
        assertThat(t).contains("Briefing Executivo do Mês", "Prefeitura de Rosario", "O que exige atenção", "Despesa com pessoal (LRF)",
                "CRÍTICO", "Radar de contratos", "BR-1/2026", "Arrecadação e caixa", "Execução orçamentária", "Mínimos constitucionais");
        assertThat(t).doesNotContain("SECRETO-B").doesNotContain("777,00").doesNotContain("Sao Luis");

        mvc.perform(get("/api/v1/executivo/briefing/exportar").with(token(TENANT_A, UUID.randomUUID(), "SECRETARIO")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("briefing: municipio sem nenhum dado fiscal ainda gera o PDF, com notas no lugar dos blocos")
    void briefingSemDados() throws Exception {
        var resposta = mvc.perform(get("/api/v1/executivo/briefing/exportar").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(texto(resposta)).contains("Ainda não há dados de arrecadação", "Ainda não há dados de execução");
    }
}
