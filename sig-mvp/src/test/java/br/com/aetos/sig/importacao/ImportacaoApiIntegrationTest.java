package br.com.aetos.sig.importacao;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.fiscal.FiscalTestDados;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Carga de planilhas e escopo por secretaria. O caso central: um SECRETARIO que tenta importar dados de OUTRA
 * secretaria tem a carga inteira recusada (403) e nada e gravado.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class ImportacaoApiIntegrationTest extends IntegrationTestBase {

    @Autowired
    private MockMvc mvc;

    private UUID eduA;
    private UUID saudeA;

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

    private void secretarias() {
        eduA = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "EDU", "Educação");
        saudeA = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "SAU", "Saúde");
    }

    private ResultActions enviar(String nome, byte[] conteudo, String modulo, String competencia, RequestPostProcessor quem) throws Exception {
        return mvc.perform(multipart("/api/v1/importacao/carga")
                .file(new MockMultipartFile("arquivo", nome, "application/octet-stream", conteudo))
                .param("modulo", modulo).param("competencia", competencia).with(quem));
    }

    private ResultActions csv(String texto, String modulo, RequestPostProcessor quem) throws Exception {
        return enviar("carga.csv", texto.getBytes(StandardCharsets.UTF_8), modulo, "2026-11", quem);
    }

    private int linhas(String tabela, UUID tenant) {
        return adminJdbc().queryForObject("SELECT count(*) FROM " + tabela + " WHERE tenant_id = ?", Integer.class, tenant);
    }

    private static byte[] xlsx(String[]... linhas) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream saida = new ByteArrayOutputStream()) {
            Sheet aba = wb.createSheet("Dados");
            for (int i = 0; i < linhas.length; i++) {
                Row row = aba.createRow(i);
                for (int c = 0; c < linhas[i].length; c++) {
                    String v = linhas[i][c];
                    if (i > 0 && c > 0) {
                        row.createCell(c).setCellValue(Double.parseDouble(v));
                    } else {
                        row.createCell(c).setCellValue(v);
                    }
                }
            }
            wb.write(saida);
            return saida.toByteArray();
        }
    }

    // ------------------------------------------------------------------ o caso central

    @Test
    @DisplayName("SECRETARIO que importa linha de OUTRA secretaria: 403 e nada e gravado")
    void secretarioNaoImportaParaOutraSecretaria() throws Exception {
        secretarias();
        String planilha = """
                secretaria;servidores;bruto;encargos;liquido
                EDU;10;1000,00;200,00;800,00
                SAU;20;2000,00;400,00;1600,00
                """;
        csv(planilha, "FOLHA", token(TENANT_A, eduA, "SECRETARIO")).andExpect(status().isForbidden());

        assertThat(linhas("fiscal_folha_secretaria", TENANT_A)).isZero();     // nem a linha da propria secretaria entrou
        assertThat(linhas("importacao_carga", TENANT_A)).isZero();
    }

    @Test
    @DisplayName("SECRETARIO: parametro de outra secretaria pelo NOME tambem e barrado")
    void secretarioNaoImportaPeloNomeDeOutra() throws Exception {
        secretarias();
        csv("secretaria;empenhado;dotacao;liquidado;pago\nSaúde;10;100;5;1\n", "EXECUCAO", token(TENANT_A, eduA, "SECRETARIO"))
                .andExpect(status().isForbidden());
        assertThat(linhas("fiscal_execucao_secretaria", TENANT_A)).isZero();
    }

    @Test
    @DisplayName("SECRETARIO importa para a propria secretaria: linha sem coluna de secretaria vai para a dele")
    void secretarioImportaParaASua() throws Exception {
        secretarias();
        csv("servidores;bruto;encargos;liquido\n10;1.000,50;200;800\n", "FOLHA", token(TENANT_A, eduA, "SECRETARIO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importadas").value(1))
                .andExpect(jsonPath("$.comErro").value(0));

        var linha = adminJdbc().queryForMap("SELECT secretaria_id, bruto, created_by FROM fiscal_folha_secretaria WHERE tenant_id = ?", TENANT_A);
        assertThat(linha.get("secretaria_id")).isEqualTo(eduA);
        assertThat((java.math.BigDecimal) linha.get("bruto")).isEqualByComparingTo("1000.50");
        assertThat(linha.get("created_by")).isEqualTo("usuario@teste.gov.br");
    }

    @Test
    @DisplayName("SECRETARIO com a propria secretaria na coluna (codigo ou nome) tambem importa")
    void secretarioComColunaDaPropria() throws Exception {
        secretarias();
        csv("secretaria;servidores;bruto;encargos;liquido\nedu;1;10;1;8\nEducação;1;10;1;8\n", "FOLHA", token(TENANT_A, eduA, "SECRETARIO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importadas").value(1))      // a segunda e a mesma secretaria: linha repetida
                .andExpect(jsonPath("$.comErro").value(1))
                .andExpect(jsonPath("$.erros[0].linha").value(3));
    }

    @Test
    @DisplayName("SECRETARIO nao carrega arrecadacao (e do municipio inteiro) e sem secretaria atribuida nao carrega nada")
    void secretarioForaDoEscopo() throws Exception {
        secretarias();
        csv("fonte;previsao;meta;arrecadado;acumulado\nISS;1;1;1;1\n", "ARRECADACAO", token(TENANT_A, eduA, "SECRETARIO"))
                .andExpect(status().isForbidden());
        csv("servidores;bruto;encargos;liquido\n1;10;1;8\n", "FOLHA", token(TENANT_A, null, "SECRETARIO"))
                .andExpect(status().isForbidden());
        assertThat(linhas("fiscal_receita_fonte", TENANT_A) + linhas("fiscal_folha_secretaria", TENANT_A)).isZero();
    }

    @Test
    @DisplayName("papeis sem permissao de carga recebem 403; sem login, 401")
    void papeis() throws Exception {
        secretarias();
        String c = "servidores;bruto;encargos;liquido\n1;10;1;8\n";
        csv(c, "FOLHA", token(TENANT_A, eduA, "CONTROLE_INTERNO")).andExpect(status().isForbidden());
        csv(c, "FOLHA", token(TENANT_A, eduA, "GESTOR_CONTRATO")).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/v1/importacao/carga").file(new MockMultipartFile("arquivo", "a.csv", "text/csv", c.getBytes()))
                .param("modulo", "FOLHA").param("competencia", "2026-11")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ PREFEITO / FINANCEIRO

    @Test
    @DisplayName("PREFEITO carrega varias secretarias de uma vez (csv ';' com numeros em formato brasileiro)")
    void prefeitoCarregaVarias() throws Exception {
        secretarias();
        String planilha = """
                Secretaria;Servidores;Bruto;Encargos;Líquido;Bruto Mês Anterior
                EDU;6.214;"R$ 14.820.000,00";3.260.000,00;11.540.000,00;14.760.000,00
                Saúde;4388;11930000.50;2630000;9310000;11410000
                """;
        csv(planilha, "FOLHA", token(TENANT_A, null, "PREFEITO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalLinhas").value(2))
                .andExpect(jsonPath("$.importadas").value(2))
                .andExpect(jsonPath("$.comErro").value(0));

        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").with(token(TENANT_A, null, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretarias.length()").value(2))
                .andExpect(jsonPath("$.secretarias[0].secretaria").value("Educação"))
                .andExpect(jsonPath("$.secretarias[0].servidores").value(6214))
                .andExpect(jsonPath("$.secretarias[0].bruto").value(14820000.0));
    }

    @Test
    @DisplayName("erros de linha nao param a carga: valida entra, invalida volta com a linha e o motivo")
    void erroParcial() throws Exception {
        secretarias();
        String planilha = """
                secretaria,dotacao,empenhado,liquidado,pago
                EDU,100,50,40,30
                SAU,100,50,60,30
                XXX,100,50,40,30
                EDU,abc,1,1,1
                """;
        csv(planilha, "EXECUCAO", token(TENANT_A, null, "FINANCEIRO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalLinhas").value(4))
                .andExpect(jsonPath("$.importadas").value(1))
                .andExpect(jsonPath("$.comErro").value(3))
                .andExpect(jsonPath("$.erros[0].linha").value(3))
                .andExpect(jsonPath("$.erros[0].mensagem").value(org.hamcrest.Matchers.containsString("estágios")))
                .andExpect(jsonPath("$.erros[1].mensagem").value(org.hamcrest.Matchers.containsString("não está cadastrada")))
                .andExpect(jsonPath("$.erros[2].linha").value(5));
        assertThat(linhas("fiscal_execucao_secretaria", TENANT_A)).isEqualTo(1);
    }

    @Test
    @DisplayName("planilha .xlsx e lida; carregar de novo a mesma competencia substitui (sem duplicar)")
    void xlsxEUpsert() throws Exception {
        secretarias();
        byte[] primeira = xlsx(new String[] {"Secretaria", "Dotação Atualizada", "Empenhado", "Liquidado", "Pago"},
                new String[] {"EDU", "100", "50", "40", "30"});
        enviar("execucao.xlsx", primeira, "EXECUCAO", "2026-11", token(TENANT_A, null, "PREFEITO"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.importadas").value(1));

        byte[] segunda = xlsx(new String[] {"Secretaria", "Dotação Atualizada", "Empenhado", "Liquidado", "Pago"},
                new String[] {"EDU", "200", "150", "140", "130"});
        enviar("execucao.xlsx", segunda, "EXECUCAO", "2026-11", token(TENANT_A, null, "PREFEITO"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.importadas").value(1));

        assertThat(linhas("fiscal_execucao_secretaria", TENANT_A)).isEqualTo(1);
        assertThat(adminJdbc().queryForObject("SELECT pago FROM fiscal_execucao_secretaria WHERE tenant_id = ?",
                java.math.BigDecimal.class, TENANT_A)).isEqualByComparingTo("130");
        assertThat(linhas("importacao_carga", TENANT_A)).isEqualTo(2);
    }

    @Test
    @DisplayName("arrecadacao por fonte: PREFEITO carrega e a tela le")
    void arrecadacao() throws Exception {
        csv("fonte;previsao anual;meta mes;arrecadado mes;acumulado\nISS;120;10;12;100\nFPM;60;5;4;50\n", "ARRECADACAO",
                token(TENANT_A, null, "PREFEITO")).andExpect(status().isOk()).andExpect(jsonPath("$.importadas").value(2));
        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_A, null, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.receitas.length()").value(2));
    }

    @Test
    @DisplayName("entradas invalidas: coluna faltando, extensao, competencia futura e arquivo vazio")
    void entradasInvalidas() throws Exception {
        secretarias();
        RequestPostProcessor quem = token(TENANT_A, null, "PREFEITO");
        csv("secretaria;bruto\nEDU;1\n", "FOLHA", quem).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("COLUNAS_AUSENTES"));
        enviar("dados.xls", new byte[] {1, 2, 3}, "FOLHA", "2026-11", quem).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("ARQUIVO_NAO_SUPORTADO"));
        enviar("dados.xlsx", "isto nao e xlsx".getBytes(), "FOLHA", "2026-11", quem).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("ARQUIVO_INVALIDO"));
        enviar("c.csv", "secretaria;servidores;bruto;encargos;liquido\nEDU;1;1;1;1\n".getBytes(), "FOLHA", "2999-01", quem)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("COMPETENCIA_FUTURA"));
        enviar("c.csv", new byte[0], "FOLHA", "2026-11", quem).andExpect(status().isUnprocessableEntity());
    }

    // ------------------------------------------------------------------ isolamento entre municipios

    @Test
    @DisplayName("a carga grava no municipio do token e nao alcanca secretaria de outro municipio")
    void isolamentoEntreMunicipios() throws Exception {
        secretarias();                                                   // EDU/SAU existem so no municipio A
        UUID eduB = FiscalTestDados.secretaria(adminJdbc(), TENANT_B, "EDUB", "Educação B");

        csv("secretaria;servidores;bruto;encargos;liquido\nEDU;1;10;1;8\n", "FOLHA", token(TENANT_B, null, "PREFEITO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importadas").value(0))           // "EDU" nao existe no municipio B
                .andExpect(jsonPath("$.erros[0].mensagem").value(org.hamcrest.Matchers.containsString("não está cadastrada")));
        csv("secretaria;servidores;bruto;encargos;liquido\nEDUB;1;10;1;8\n", "FOLHA", token(TENANT_B, null, "PREFEITO"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.importadas").value(1));

        assertThat(linhas("fiscal_folha_secretaria", TENANT_A)).isZero();
        assertThat(linhas("fiscal_folha_secretaria", TENANT_B)).isEqualTo(1);
        assertThat(adminJdbc().queryForObject("SELECT secretaria_id FROM fiscal_folha_secretaria WHERE tenant_id = ?", UUID.class, TENANT_B))
                .isEqualTo(eduB);
        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").with(token(TENANT_A, null, "PREFEITO"))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("historico de cargas: cada municipio ve so as proprias; usuario de secretaria, so as da sua secretaria")
    void historico() throws Exception {
        secretarias();
        csv("servidores;bruto;encargos;liquido\n1;10;1;8\n", "FOLHA", token(TENANT_A, eduA, "SECRETARIO")).andExpect(status().isOk());
        csv("secretaria;servidores;bruto;encargos;liquido\nSAU;1;10;1;8\n", "FOLHA", token(TENANT_A, null, "PREFEITO")).andExpect(status().isOk());

        mvc.perform(get("/api/v1/importacao/cargas").with(token(TENANT_A, null, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/importacao/cargas").with(token(TENANT_A, eduA, "SECRETARIO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].secretaria").value("Educação"));
        mvc.perform(get("/api/v1/importacao/cargas").with(token(TENANT_B, null, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    // ------------------------------------------------------------------ caixa e minimos constitucionais

    @Test
    @DisplayName("CAIXA: grava saldos por origem e a obrigacao unica; reenviar substitui sem duplicar")
    void caixaGravaSaldosEObrigacao() throws Exception {
        String planilha = """
                origem;vinculado;saldo;obrigacoes_a_pagar
                Recursos livres;nao;1.500.000,00;900.000,00
                FUNDEB;sim;400.000,00;
                """;
        csv(planilha, "CAIXA", token(TENANT_A, null, "FINANCEIRO")).andExpect(status().isOk())
                .andExpect(jsonPath("$.importadas").value(2)).andExpect(jsonPath("$.comErro").value(0));
        assertThat(linhas("fiscal_caixa_saldo", TENANT_A)).isEqualTo(2);
        assertThat(adminJdbc().queryForObject("SELECT obrigacoes_a_pagar FROM fiscal_caixa_obrigacao WHERE tenant_id = ?",
                java.math.BigDecimal.class, TENANT_A)).isEqualByComparingTo("900000.00");
        assertThat(adminJdbc().queryForObject("SELECT vinculado FROM fiscal_caixa_saldo WHERE tenant_id = ? AND origem = 'FUNDEB'",
                Boolean.class, TENANT_A)).isTrue();

        csv("origem;vinculado;saldo;obrigacoes_a_pagar\nRecursos livres;nao;2.000.000,00;950.000,00\n", "CAIXA",
                token(TENANT_A, null, "PREFEITO")).andExpect(status().isOk());
        assertThat(linhas("fiscal_caixa_saldo", TENANT_A)).isEqualTo(2);
        assertThat(adminJdbc().queryForObject("SELECT saldo FROM fiscal_caixa_saldo WHERE tenant_id = ? AND origem = 'Recursos livres'",
                java.math.BigDecimal.class, TENANT_A)).isEqualByComparingTo("2000000.00");
        assertThat(linhas("fiscal_caixa_obrigacao", TENANT_A)).isEqualTo(1);
    }

    @Test
    @DisplayName("CAIXA: obrigacoes divergentes, 'vinculado' invalido e origem repetida viram erro de linha")
    void caixaValidaLinhas() throws Exception {
        String planilha = """
                origem;vinculado;saldo;obrigacoes_a_pagar
                A;nao;100,00;50,00
                B;talvez;100,00;50,00
                C;sim;100,00;70,00
                A;sim;100,00;50,00
                """;
        csv(planilha, "CAIXA", token(TENANT_A, null, "FINANCEIRO")).andExpect(status().isOk())
                .andExpect(jsonPath("$.importadas").value(1)).andExpect(jsonPath("$.comErro").value(3));
    }

    @Test
    @DisplayName("MINIMOS: grava percentuais (aceita %), recusa fora de 0-100 e substitui ao reenviar")
    void minimosGravaEValida() throws Exception {
        String planilha = """
                area;fundamento;minimo_pct;aplicado_pct
                Educação;CF art. 212;25;27,4%
                Saúde;LC 141/2012;15;120
                """;
        csv(planilha, "MINIMOS", token(TENANT_A, null, "FINANCEIRO"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.importadas").value(1)).andExpect(jsonPath("$.comErro").value(1));
        assertThat(adminJdbc().queryForObject("SELECT aplicado_pct FROM fiscal_minimo_constitucional WHERE tenant_id = ? AND area = 'Educação'",
                java.math.BigDecimal.class, TENANT_A)).isEqualByComparingTo("27.40");

        csv("area;fundamento;minimo_pct;aplicado_pct\nEducação;CF art. 212;25;26\n", "MINIMOS", token(TENANT_A, null, "PREFEITO"))
                .andExpect(status().isOk());
        assertThat(linhas("fiscal_minimo_constitucional", TENANT_A)).isEqualTo(1);
    }

    @Test
    @DisplayName("CAIXA e MINIMOS sao do municipio: SECRETARIO e recusado (403) e nada e gravado")
    void secretarioNaoCarregaCaixaNemMinimos() throws Exception {
        secretarias();
        csv("origem;vinculado;saldo\nA;nao;10,00\n", "CAIXA", token(TENANT_A, eduA, "SECRETARIO")).andExpect(status().isForbidden());
        csv("area;fundamento;minimo_pct;aplicado_pct\nX;Y;25;26\n", "MINIMOS", token(TENANT_A, eduA, "SECRETARIO")).andExpect(status().isForbidden());
        assertThat(linhas("fiscal_caixa_saldo", TENANT_A)).isZero();
        assertThat(linhas("fiscal_minimo_constitucional", TENANT_A)).isZero();
    }

    @Test
    @DisplayName("CAIXA: a carga de um municipio nao aparece no outro")
    void caixaIsolaMunicipios() throws Exception {
        csv("origem;vinculado;saldo\nA;nao;10,00\n", "CAIXA", token(TENANT_A, null, "FINANCEIRO")).andExpect(status().isOk());
        assertThat(linhas("fiscal_caixa_saldo", TENANT_A)).isEqualTo(1);
        assertThat(linhas("fiscal_caixa_saldo", TENANT_B)).isZero();
    }
}
