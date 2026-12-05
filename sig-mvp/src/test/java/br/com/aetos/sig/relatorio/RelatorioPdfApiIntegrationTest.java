package br.com.aetos.sig.relatorio;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.fiscal.FiscalTestDados;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PDFs de folha, contratos, comprovante e processo: formato do arquivo, papeis, e a regra de ouro do isolamento.
 * O texto de cada PDF e extraido e conferido: o municipio A nunca recebe nome, valor ou registro do municipio B.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class RelatorioPdfApiIntegrationTest extends IntegrationTestBase {

    private static final LocalDate NOV = LocalDate.of(2026, 11, 1);

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwtDe(tenant, null, papeis);
    }

    private static RequestPostProcessor tokenTerceirizada(UUID tenant, String cnpj) {
        return jwtDe(tenant, cnpj, "TERCEIRIZADA");
    }

    private static RequestPostProcessor jwtDe(UUID tenant, String cnpj, String... papeis) {
        return jwt()
                .jwt(j -> {
                    j.claim("email", "gestor@teste.gov.br").claim("roles", List.of(papeis))
                            .claim("tenant_id", tenant.toString());
                    if (cnpj != null) {
                        j.claim("fornecedor_cnpj", cnpj);
                    }
                })
                .authorities(AuthorityUtils.createAuthorityList(
                        Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private UUID contrato(UUID tenant, String numero, String fornecedor, String cnpj) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO contrato (id, tenant_id, numero, ano, modalidade, objeto, tipo_objeto, mao_de_obra_dedicada,
                    secretaria_codigo, secretaria_nome, fornecedor_cnpj, fornecedor_razao_social, valor_inicial, valor_atual,
                    limite_acrescimo_pct, data_assinatura, vigencia_inicio, vigencia_fim_original, vigencia_fim_atual)
                VALUES (?, ?, ?, 2026, 'PREGAO', ?, 'SERVICO_CONTINUO', true, 'SEMAU', 'Meio Ambiente', ?, ?, 1234.56, 1234.56,
                    25, '2026-01-01', '2026-01-01', '2026-12-31', '2026-12-31')
                """, id, tenant, numero, "Objeto do contrato " + numero, cnpj, fornecedor);
        return id;
    }

    private UUID comprovante(UUID tenant, UUID contrato, String documento) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO comprovante_terceirizada (id, tenant_id, contrato_id, competencia, tipo_comprovante, numero_documento)
                VALUES (?, ?, ?, '2026-11-01', 'GFIP', ?)""", id, tenant, contrato, documento);
        return id;
    }

    private UUID processo(UUID tenant, String numero, String assunto) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO processo (id, tenant_id, numero, tipo, assunto, prioridade, status_atual, mesa_atual, entrou_na_mesa_em)
                VALUES (?, ?, ?, 'ADITIVO', ?, 'VIP', 'EM_ANALISE', 'GABINETE', ?)""",
                id, tenant, numero, assunto, Timestamp.from(Instant.now()));
        return id;
    }

    private byte[] baixar(String url, RequestPostProcessor quem) throws Exception {
        return mvc.perform(get(url).with(quem))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_PDF_VALUE))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.startsWith("attachment")))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andReturn().getResponse().getContentAsByteArray();
    }

    private static String texto(byte[] pdf) throws IOException {
        assertThat(new String(pdf, 0, 5)).isEqualTo("%PDF-");
        PdfReader leitor = new PdfReader(pdf);
        PdfTextExtractor extrator = new PdfTextExtractor(leitor);
        StringBuilder sb = new StringBuilder();
        for (int p = 1; p <= leitor.getNumberOfPages(); p++) {
            sb.append(extrator.getTextFromPage(p)).append('\n');
        }
        leitor.close();
        return sb.toString();
    }

    @Test
    @DisplayName("folha: PDF com cabecalho do municipio e so os valores dele (RLS)")
    void folhaIsolaMunicipios() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);
        FiscalTestDados.semear(adminJdbc(), TENANT_B, NOV, 999);

        String a = texto(baixar("/api/v1/fiscal/folha-de-pagamento/exportar", token(TENANT_A, "PREFEITO")));
        assertThat(a).contains("SIG", "Prefeitura de Rosario", "Emitido em", "Folha de Pagamento", "Efetivos", "R$ 100,00");
        assertThat(a).doesNotContain("Sao Luis").doesNotContain("999,00");

        String b = texto(baixar("/api/v1/fiscal/folha-de-pagamento/exportar", token(TENANT_B, "FINANCEIRO")));
        assertThat(b).contains("Prefeitura de Sao Luis", "R$ 999,00");
        assertThat(b).doesNotContain("Rosario").doesNotContain("R$ 100,00");
    }

    @Test
    @DisplayName("folha: sem dados no municipio e 404, mesmo havendo dados no vizinho; papel de fora e 403")
    void folhaSemDadosEPapeis() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_B, NOV, 999);
        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento/exportar").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento/exportar").with(token(TENANT_B, "GESTOR_CONTRATO")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento/exportar")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("contratos: cada municipio recebe so os proprios contratos")
    void contratosIsolaMunicipios() throws Exception {
        contrato(TENANT_A, "A-01", "Fornecedor Alfa Ltda", "11111111000191");
        contrato(TENANT_B, "B-01", "Fornecedor Beta Ltda", "22222222000191");

        String a = texto(baixar("/api/v1/contratos/exportar", token(TENANT_A, "PREFEITO")));
        assertThat(a).contains("Prefeitura de Rosario", "Relação de Contratos", "Fornecedor Alfa Ltda", "A-01/2026");
        assertThat(a).doesNotContain("Beta").doesNotContain("B-01").doesNotContain("Sao Luis");

        String b = texto(baixar("/api/v1/contratos/exportar", token(TENANT_B, "CONTROLE_INTERNO")));
        assertThat(b).contains("Fornecedor Beta Ltda").doesNotContain("Alfa").doesNotContain("A-01");
    }

    @Test
    @DisplayName("contratos: papeis sem leitura recebem 403")
    void contratosPapeis() throws Exception {
        mvc.perform(get("/api/v1/contratos/exportar").with(token(TENANT_A, "FINANCEIRO"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/contratos/exportar").with(token(TENANT_A, "TERCEIRIZADA"))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("comprovante: o do proprio municipio sai; o de outro municipio e 404 (RLS), nunca o PDF dele")
    void comprovanteIsolaMunicipios() throws Exception {
        UUID cA = contrato(TENANT_A, "A-01", "Fornecedor Alfa Ltda", "11111111000191");
        UUID cB = contrato(TENANT_B, "B-01", "Fornecedor Beta Ltda", "22222222000191");
        UUID kA = comprovante(TENANT_A, cA, "DOC-ALFA-777");
        UUID kB = comprovante(TENANT_B, cB, "DOC-BETA-888");

        String a = texto(baixar("/api/v1/comprovantes/" + kA + "/exportar", token(TENANT_A, "FISCAL")));
        assertThat(a).contains("Prefeitura de Rosario", "DOC-ALFA-777", "Fornecedor Alfa Ltda", "GFIP");
        assertThat(a).doesNotContain("BETA");

        mvc.perform(get("/api/v1/comprovantes/" + kB + "/exportar").with(token(TENANT_A, "FISCAL")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/comprovantes/" + kA + "/exportar").with(token(TENANT_B, "FISCAL")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("comprovante: empresa terceirizada so baixa o do proprio CNPJ")
    void comprovanteTerceirizada() throws Exception {
        UUID c = contrato(TENANT_A, "A-01", "Fornecedor Alfa Ltda", "11111111000191");
        UUID k = comprovante(TENANT_A, c, "DOC-ALFA-777");

        baixar("/api/v1/comprovantes/" + k + "/exportar", tokenTerceirizada(TENANT_A, "11111111000191"));
        mvc.perform(get("/api/v1/comprovantes/" + k + "/exportar").with(tokenTerceirizada(TENANT_A, "99999999000199")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/comprovantes/" + k + "/exportar").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("processo: o do proprio municipio sai; o de outro municipio e 404")
    void processoIsolaMunicipios() throws Exception {
        UUID pA = processo(TENANT_A, "2026/0001", "Aditivo da limpeza urbana");
        UUID pB = processo(TENANT_B, "2026/0002", "Aditivo da merenda escolar");

        String a = texto(baixar("/api/v1/processos/" + pA + "/exportar", token(TENANT_A, "PREFEITO")));
        assertThat(a).contains("Prefeitura de Rosario", "Processo 2026/0001", "Aditivo da limpeza urbana", "GABINETE");
        assertThat(a).doesNotContain("merenda");

        mvc.perform(get("/api/v1/processos/" + pB + "/exportar").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processos/" + pA + "/exportar").with(token(TENANT_A, "FINANCEIRO")))
                .andExpect(status().isForbidden());
    }
}
