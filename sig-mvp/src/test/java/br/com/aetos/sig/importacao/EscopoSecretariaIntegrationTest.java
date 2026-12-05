package br.com.aetos.sig.importacao;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.fiscal.FiscalTestDados;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Hierarquia de secretarias: o que PREFEITO, SECRETARIO e GESTOR_CONTRATO enxergam nos modulos fiscais, contratos e PDFs. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class EscopoSecretariaIntegrationTest extends IntegrationTestBase {

    private static final LocalDate NOV = LocalDate.of(2026, 11, 1);

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor token(UUID tenant, UUID secretaria, String... papeis) {
        return jwt()
                .jwt(j -> {
                    j.claim("email", "usuario@teste.gov.br").claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString());
                    if (secretaria != null) {
                        j.claim("secretaria_id", secretaria.toString());
                    }
                })
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private UUID sec(String codigo, String nome) {
        return FiscalTestDados.secretaria(adminJdbc(), TENANT_A, codigo, nome);
    }

    private void folha(UUID secretaria, int servidores, int bruto) {
        adminJdbc().update("""
                INSERT INTO fiscal_folha_secretaria (tenant_id, competencia, secretaria_id, servidores, bruto, encargos, liquido, bruto_mes_anterior)
                VALUES (?, ?, ?, ?, ?, 1, ?, ?)""", TENANT_A, NOV, secretaria, servidores, bruto, bruto, bruto);
    }

    private void execucao(UUID secretaria, int dotacao) {
        adminJdbc().update("""
                INSERT INTO fiscal_execucao_secretaria (tenant_id, competencia, secretaria_id, dotacao_atualizada, empenhado, liquidado, pago)
                VALUES (?, ?, ?, ?, 1, 1, 1)""", TENANT_A, NOV, secretaria, dotacao);
    }

    private UUID contrato(String numero, String codigo, String nome, String fornecedor) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO contrato (id, tenant_id, numero, ano, modalidade, objeto, tipo_objeto, mao_de_obra_dedicada,
                    secretaria_codigo, secretaria_nome, fornecedor_cnpj, fornecedor_razao_social, valor_inicial, valor_atual,
                    limite_acrescimo_pct, data_assinatura, vigencia_inicio, vigencia_fim_original, vigencia_fim_atual)
                VALUES (?, ?, ?, 2026, 'PREGAO', 'Objeto', 'SERVICO_CONTINUO', true, ?, ?, '11111111000191', ?, 100, 100,
                    25, '2026-01-01', '2026-01-01', '2026-12-31', '2026-12-31')""", id, TENANT_A, numero, codigo, nome, fornecedor);
        return id;
    }

    @Test
    @DisplayName("folha: PREFEITO ve todas as secretarias e o recorte por vinculo; SECRETARIO so a propria")
    void folhaPorEscopo() throws Exception {
        UUID edu = sec("EDU", "Educação");
        UUID sau = sec("SAU", "Saúde");
        folha(edu, 10, 111);
        folha(sau, 20, 222);
        FiscalTestDados.semear(adminJdbc(), TENANT_A, LocalDate.of(2026, 10, 1), 5);   // outra competencia, com vinculos

        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").param("competencia", "2026-11").with(token(TENANT_A, null, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.secretarias.length()").value(2));

        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretarias.length()").value(1))
                .andExpect(jsonPath("$.secretarias[0].secretaria").value("Educação"))
                .andExpect(jsonPath("$.secretarias[0].bruto").value(111))
                .andExpect(jsonPath("$.vinculos.length()").value(0))
                .andExpect(jsonPath("$.pessoal").doesNotExist());

        // Saude nao aparece de jeito nenhum para a Educacao, nem pedindo a competencia
        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").param("competencia", "2026-11").with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(jsonPath("$.secretarias[?(@.secretaria == 'Saúde')]").isEmpty());
    }

    @Test
    @DisplayName("execucao: SECRETARIO so a propria secretaria, sem os minimos do municipio")
    void execucaoPorEscopo() throws Exception {
        UUID edu = sec("EDU", "Educação");
        UUID sau = sec("SAU", "Saúde");
        execucao(edu, 500);
        execucao(sau, 900);
        adminJdbc().update("INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct, aplicado_pct) VALUES (?, ?, 'Ensino', 'CF', 25, 27)", TENANT_A, NOV);

        mvc.perform(get("/api/v1/fiscal/execucao-orcamentaria").with(token(TENANT_A, sau, "SECRETARIO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretarias.length()").value(1))
                .andExpect(jsonPath("$.secretarias[0].dotacaoAtualizada").value(900))
                .andExpect(jsonPath("$.minimos.length()").value(0));
        mvc.perform(get("/api/v1/fiscal/execucao-orcamentaria").with(token(TENANT_A, null, "PREFEITO")))
                .andExpect(jsonPath("$.secretarias.length()").value(2)).andExpect(jsonPath("$.minimos.length()").value(1));
    }

    @Test
    @DisplayName("SECRETARIO sem secretaria atribuida nao ve nada; arrecadacao e do municipio (403)")
    void falhaFechada() throws Exception {
        UUID edu = sec("EDU", "Educação");
        folha(edu, 10, 111);
        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").with(token(TENANT_A, null, "SECRETARIO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_A, edu, "SECRETARIO"))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("PDF da folha respeita a secretaria do usuario e o cabecalho informa o recorte")
    void pdfRespeitaSecretaria() throws Exception {
        UUID edu = sec("EDU", "Educação");
        UUID sau = sec("SAU", "Saúde");
        folha(edu, 10, 111);
        folha(sau, 20, 222);

        byte[] pdf = mvc.perform(get("/api/v1/fiscal/folha/exportar").with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        com.lowagie.text.pdf.PdfReader leitor = new com.lowagie.text.pdf.PdfReader(pdf);
        String texto = new com.lowagie.text.pdf.parser.PdfTextExtractor(leitor).getTextFromPage(1);
        leitor.close();
        assertThat(texto).contains("Secretaria: Educação", "Educação").doesNotContain("Saúde");

        byte[] todas = mvc.perform(get("/api/v1/fiscal/folha/exportar").with(token(TENANT_A, null, "PREFEITO")))
                .andReturn().getResponse().getContentAsByteArray();
        leitor = new com.lowagie.text.pdf.PdfReader(todas);
        String textoTodas = new com.lowagie.text.pdf.parser.PdfTextExtractor(leitor).getTextFromPage(1);
        leitor.close();
        assertThat(textoTodas).contains("Todas as secretarias", "Educação", "Saúde");
    }

    @Test
    @DisplayName("contratos: GESTOR_CONTRATO ve so os da propria secretaria; PREFEITO ve todos; outro contrato e 404")
    void contratosPorEscopo() throws Exception {
        UUID edu = sec("EDU", "Educação");
        sec("SAU", "Saúde");
        UUID cEdu = contrato("001", "EDU", "Educação", "Alfa Ltda");
        UUID cSau = contrato("002", "SAU", "Saúde", "Beta Ltda");

        mvc.perform(get("/api/v1/contratos").with(token(TENANT_A, null, "PREFEITO")))
                .andExpect(jsonPath("$.conteudo.length()").value(2));
        mvc.perform(get("/api/v1/contratos").with(token(TENANT_A, edu, "GESTOR_CONTRATO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conteudo.length()").value(1))
                .andExpect(jsonPath("$.conteudo[0].numero").value("001"));
        mvc.perform(get("/api/v1/contratos/" + cEdu).with(token(TENANT_A, edu, "GESTOR_CONTRATO"))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/contratos/" + cSau).with(token(TENANT_A, edu, "GESTOR_CONTRATO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/contratos/" + cSau + "/aditivos").with(token(TENANT_A, edu, "GESTOR_CONTRATO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/contratos/alertas").with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(status().isOk());

        // PDF de contratos tambem so traz os da secretaria
        byte[] pdf = mvc.perform(get("/api/v1/contratos/exportar").with(token(TENANT_A, edu, "GESTOR_CONTRATO")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        com.lowagie.text.pdf.PdfReader leitor = new com.lowagie.text.pdf.PdfReader(pdf);
        String texto = new com.lowagie.text.pdf.parser.PdfTextExtractor(leitor).getTextFromPage(1);
        leitor.close();
        assertThat(texto).contains("Alfa Ltda").doesNotContain("Beta Ltda");
    }

    @Test
    @DisplayName("GESTOR_CONTRATO nao cadastra contrato em outra secretaria (403)")
    void gestorNaoCadastraEmOutraSecretaria() throws Exception {
        UUID edu = sec("EDU", "Educação");
        sec("SAU", "Saúde");
        String corpo = """
                {"numero":"777","ano":2026,"modalidade":"PREGAO","objeto":"Objeto do contrato de teste",
                 "tipoObjeto":"COMPRA","maoDeObraDedicada":false,"secretariaCodigo":"SAU","secretariaNome":"Saúde",
                 "fornecedorCnpj":"11111111000191","fornecedorRazaoSocial":"Gama Ltda","valorInicial":1000,
                 "dataAssinatura":"2026-01-01","vigenciaInicio":"2026-01-01","vigenciaFimOriginal":"2026-12-31"}""";
        mvc.perform(post("/api/v1/contratos").with(token(TENANT_A, edu, "GESTOR_CONTRATO"))
                        .contentType("application/json").content(corpo))
                .andExpect(status().isForbidden());
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM contrato WHERE tenant_id = ?", Integer.class, TENANT_A)).isZero();
    }

    @Test
    @DisplayName("secretarias: listagem por escopo, criacao so por administracao, duplicadas dao 409")
    void secretariasApi() throws Exception {
        UUID edu = sec("EDU", "Educação");
        sec("SAU", "Saúde");

        mvc.perform(get("/api/v1/secretarias").with(token(TENANT_A, null, "PREFEITO"))).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/secretarias").with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].codigo").value("EDU"));
        mvc.perform(get("/api/v1/secretarias").with(token(TENANT_B, null, "PREFEITO"))).andExpect(jsonPath("$.length()").value(0));

        String nova = "{\"codigo\":\"OBR\",\"nome\":\"Obras\"}";
        mvc.perform(post("/api/v1/secretarias").with(token(TENANT_A, null, "SECRETARIO")).contentType("application/json").content(nova))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/secretarias").with(token(TENANT_A, null, "PREFEITO")).contentType("application/json").content(nova))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/secretarias").with(token(TENANT_A, null, "PREFEITO")).contentType("application/json").content(nova))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("RLS nas tabelas novas: secretaria e importacao_carga isoladas por municipio; WITH CHECK barra gravar no vizinho")
    void rlsDasTabelasNovas() {
        sec("EDU", "Educação");
        FiscalTestDados.secretaria(adminJdbc(), TENANT_B, "EDU", "Educação B");
        for (String tabela : List.of("secretaria", "importacao_carga")) {
            var estado = adminJdbc().queryForMap("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname = ?", tabela);
            assertThat(estado.get("relrowsecurity")).isEqualTo(true);
            assertThat(estado.get("relforcerowsecurity")).isEqualTo(true);
        }
        org.springframework.jdbc.core.JdbcTemplate app = jdbcDaAplicacao();
        assertThat(comoTenant(TENANT_A, () -> app.queryForObject("SELECT count(*) FROM secretaria", Integer.class))).isEqualTo(1);
        assertThat(comoTenant(TENANT_B, () -> app.queryForObject("SELECT nome FROM secretaria", String.class))).isEqualTo("Educação B");
        assertThat(semTenant(() -> app.queryForObject("SELECT count(*) FROM secretaria", Integer.class))).isZero();

        // tenant A tentando gravar uma linha em nome do B: barrado pelo RLS (WITH CHECK)
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update(
                "INSERT INTO secretaria (tenant_id, codigo, nome) VALUES (?, 'XXX', 'Invasora')", TENANT_B)))
                .hasStackTraceContaining("row-level security");
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update(
                "INSERT INTO fiscal_receita_fonte (tenant_id, competencia, fonte, previsao_anual, meta_mes, arrecadado_mes, acumulado, acumulado_ano_anterior) VALUES (?, ?, 'ISS', 1, 1, 1, 1, 1)",
                TENANT_B, NOV)))
                .hasStackTraceContaining("row-level security");
        // e nem DELETE em secretaria
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update("DELETE FROM secretaria WHERE false")))
                .hasStackTraceContaining("permission denied");
    }

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcApp;

    private org.springframework.jdbc.core.JdbcTemplate jdbcDaAplicacao() {
        return jdbcApp;
    }
}
