package br.com.aetos.sig.fiscal;

import br.com.aetos.sig.IntegrationTestBase;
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

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Divida ativa (agregacao, carga por planilha) e "lancado vs. arrecadado": valores, papeis e isolamento por municipio. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class DividaAtivaApiIntegrationTest extends IntegrationTestBase {

    private static final LocalDate NOV = LocalDate.of(2026, 11, 1);

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor token(UUID tenant, UUID secretaria, String... papeis) {
        return jwt().jwt(j -> {
                    j.subject(UUID.randomUUID().toString()).claim("email", "financeiro@teste.gov.br")
                            .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString());
                    if (secretaria != null) j.claim("secretaria_id", secretaria.toString());
                })
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return token(tenant, null, papeis);
    }

    private void divida(UUID tenant, LocalDate comp, String tributo, String faixa, String bairro, int qtd, String saldo, String rec) {
        adminJdbc().update("""
                INSERT INTO divida_ativa (tenant_id, competencia, tributo, faixa_atraso, bairro, qtd_inscricoes, saldo_aberto, recuperado)
                VALUES (?, ?, ?, ?, ?, ?, ?::numeric, ?::numeric)""", tenant, comp, tributo, faixa, bairro, qtd, saldo, rec);
    }

    private void receita(UUID tenant, String fonte, String meta, String arrecadado, String lancado) {
        adminJdbc().update("""
                INSERT INTO fiscal_receita_fonte (tenant_id, competencia, fonte, previsao_anual, meta_mes, arrecadado_mes, acumulado,
                                                  acumulado_ano_anterior, lancado_mes)
                VALUES (?, ?, ?, 1000, ?::numeric, ?::numeric, 1, 1, ?::numeric)""", tenant, NOV, fonte, meta, arrecadado, lancado);
    }

    private ResultActions csv(String texto, String modulo, RequestPostProcessor quem) throws Exception {
        return mvc.perform(multipart("/api/v1/importacao/carga")
                .file(new MockMultipartFile("arquivo", "carga.csv", "text/csv", texto.getBytes(StandardCharsets.UTF_8)))
                .param("modulo", modulo).param("competencia", "2026-11").with(quem));
    }

    // ------------------------------------------------------------------ divida ativa

    @Test
    @DisplayName("divida-ativa: totais, taxa de recuperacao, concentracao e fatias por tributo, faixa e bairro")
    void dividaAtiva() throws Exception {
        divida(TENANT_A, NOV, "IPTU", "ACIMA_365_DIAS", "Centro", 10, "600.00", "0");
        divida(TENANT_A, NOV, "IPTU", "ATE_90_DIAS", "Centro", 5, "200.00", "50.00");
        divida(TENANT_A, NOV, "ISS", "ATE_90_DIAS", "Vila Nova", 4, "200.00", "50.00");
        divida(TENANT_A, NOV.minusMonths(1), "IPTU", "ATE_90_DIAS", "Centro", 99, "99999.00", "0");   // competencia antiga: nao entra

        mvc.perform(get("/api/v1/fiscal/divida-ativa").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.competencia").value("2026-11-01"))
                .andExpect(jsonPath("$.saldoAberto").value(1000.0))
                .andExpect(jsonPath("$.recuperado").value(100.0))
                .andExpect(jsonPath("$.inscricoes").value(19))
                .andExpect(jsonPath("$.taxaRecuperacaoPct").value(9.1))
                .andExpect(jsonPath("$.acima365Pct").value(60.0))
                .andExpect(jsonPath("$.concentracaoTop3Pct").value(100.0))
                .andExpect(jsonPath("$.porTributo", hasSize(2)))
                .andExpect(jsonPath("$.porTributo[0].chave").value("IPTU"))
                .andExpect(jsonPath("$.porTributo[0].participacaoPct").value(80.0))
                .andExpect(jsonPath("$.porFaixa[0].chave").value("ATE_90_DIAS"))
                .andExpect(jsonPath("$.porBairro[0].chave").value("Centro"))
                .andExpect(jsonPath("$.matriz", hasSize(3)));

        mvc.perform(get("/api/v1/fiscal/divida-ativa").param("competencia", "2026-10").with(token(TENANT_A, "FINANCEIRO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saldoAberto").value(99999.0));
    }

    @Test
    @DisplayName("divida-ativa: cada municipio ve so a sua; sem carga e 404; papeis fora da lista e secretario: 403")
    void dividaIsoladaEProtegida() throws Exception {
        divida(TENANT_A, NOV, "IPTU", "ATE_90_DIAS", "Centro", 1, "100.00", "0");
        divida(TENANT_B, NOV, "IPTU", "ATE_90_DIAS", "Porto", 1, "777.00", "0");

        mvc.perform(get("/api/v1/fiscal/divida-ativa").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.saldoAberto").value(100.0))
                .andExpect(jsonPath("$.porBairro[0].chave").value("Centro"));
        mvc.perform(get("/api/v1/fiscal/divida-ativa").with(token(TENANT_B, "CONTROLE_INTERNO")))
                .andExpect(jsonPath("$.saldoAberto").value(777.0))
                .andExpect(jsonPath("$.porBairro[0].chave").value("Porto"));

        adminJdbc().update("DELETE FROM divida_ativa WHERE tenant_id = ?", TENANT_B);
        mvc.perform(get("/api/v1/fiscal/divida-ativa").with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());

        UUID edu = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "EDU", "Educação");
        mvc.perform(get("/api/v1/fiscal/divida-ativa").with(token(TENANT_A, edu, "SECRETARIO"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/fiscal/divida-ativa").with(token(TENANT_A, "FISCAL"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/fiscal/divida-ativa")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------ lancado vs arrecadado

    @Test
    @DisplayName("arrecadacao: lancado vs. arrecadado por fonte e no total (so fontes com lancamento informado)")
    void lancadoVsArrecadado() throws Exception {
        receita(TENANT_A, "IPTU", "3000", "1940", "3900");
        receita(TENANT_A, "ISS", "9000", "9000", "10000");
        receita(TENANT_A, "FPM", "5000", "8000", "0");      // sem lancamento: nao entra na conta

        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receitas[?(@.fonte=='IPTU')].lancadoMes").value(org.hamcrest.Matchers.contains(3900.0)))
                .andExpect(jsonPath("$.receitas[?(@.fonte=='IPTU')].inadimplenciaPct").value(org.hamcrest.Matchers.contains(50.3)))
                .andExpect(jsonPath("$.receitas[?(@.fonte=='ISS')].inadimplenciaPct").value(org.hamcrest.Matchers.contains(10.0)))
                .andExpect(jsonPath("$.receitas[?(@.fonte=='FPM')].lancadoMes").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.receitas[?(@.fonte=='FPM')].inadimplenciaPct").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$.lancadoVsArrecadado.lancado").value(13900.0))
                .andExpect(jsonPath("$.lancadoVsArrecadado.arrecadado").value(10940.0))
                .andExpect(jsonPath("$.lancadoVsArrecadado.naoArrecadado").value(2960.0))
                .andExpect(jsonPath("$.lancadoVsArrecadado.inadimplenciaPct").value(21.3));
    }

    @Test
    @DisplayName("arrecadacao sem nenhum lancamento informado: lancadoVsArrecadado nulo (a tela esconde o bloco)")
    void semLancamento() throws Exception {
        receita(TENANT_A, "FPM", "5000", "8000", "0");
        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lancadoVsArrecadado").doesNotExist());
    }

    // ------------------------------------------------------------------ carga por planilha

    @Test
    @DisplayName("carga DIVIDA_ATIVA: grava agregado, aceita faixa em texto, recusa so a linha ruim e substitui ao reenviar")
    void cargaDividaAtiva() throws Exception {
        String cab = "tributo;faixa_atraso;bairro;qtd_inscricoes;saldo_aberto;recuperado\n";
        csv(cab
                + "iptu;até 90 dias;Centro;10;1.500,50;200,00\n"
                + "IPTU;acima de 365;Centro;4;8.000,00;0\n"
                + "ISS;91 a 180;Vila Nova;3;2.000,00;\n"
                + "ISS;ontem;Vila Nova;3;2.000,00;0\n"
                + "IPTU;ate 90 dias;Centro;1;1,00;0\n",      // repete a chave da primeira (tributo+faixa+bairro)
                "DIVIDA_ATIVA", token(TENANT_A, "FINANCEIRO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.importadas").value(3))
                .andExpect(jsonPath("$.comErro").value(2))
                .andExpect(jsonPath("$.erros[0].mensagem").value(containsString("Faixa de atraso inválida")))
                .andExpect(jsonPath("$.erros[1].mensagem").value(containsString("já aparece")));

        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM divida_ativa WHERE tenant_id = ?", Integer.class, TENANT_A)).isEqualTo(3);
        assertThat(adminJdbc().queryForObject("SELECT saldo_aberto FROM divida_ativa WHERE tenant_id = ? AND tributo = 'IPTU' AND faixa_atraso = 'ATE_90_DIAS'",
                java.math.BigDecimal.class, TENANT_A)).isEqualByComparingTo("1500.50");
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM divida_ativa WHERE tenant_id = ?", Integer.class, TENANT_B)).isZero();

        // reenviar a mesma competencia substitui (upsert), sem duplicar
        csv(cab + "IPTU;até 90 dias;Centro;12;1.800,00;300,00\n", "DIVIDA_ATIVA", token(TENANT_A, "FINANCEIRO"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.importadas").value(1));
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM divida_ativa WHERE tenant_id = ?", Integer.class, TENANT_A)).isEqualTo(3);
        assertThat(adminJdbc().queryForObject("SELECT saldo_aberto FROM divida_ativa WHERE tenant_id = ? AND tributo = 'IPTU' AND faixa_atraso = 'ATE_90_DIAS'",
                java.math.BigDecimal.class, TENANT_A)).isEqualByComparingTo("1800.00");
    }

    @Test
    @DisplayName("carga DIVIDA_ATIVA: e do municipio — usuario de secretaria nao carrega; colunas faltando derrubam a carga")
    void cargaDividaAtivaPermissoes() throws Exception {
        UUID edu = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "EDU", "Educação");
        csv("tributo;faixa_atraso;bairro;qtd_inscricoes;saldo_aberto\nIPTU;ate 90 dias;Centro;1;10,00\n", "DIVIDA_ATIVA",
                token(TENANT_A, edu, "SECRETARIO")).andExpect(status().isForbidden());
        csv("tributo;bairro\nIPTU;Centro\n", "DIVIDA_ATIVA", token(TENANT_A, "PREFEITO"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("COLUNAS_AUSENTES"));
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM divida_ativa", Integer.class)).isZero();
    }

    @Test
    @DisplayName("carga ARRECADACAO com a coluna opcional lancado_mes alimenta o lancado vs. arrecadado")
    void cargaArrecadacaoComLancado() throws Exception {
        csv("fonte;previsao_anual;meta_mes;arrecadado_mes;acumulado;lancado_mes\nIPTU;1000;300;194;800;390\n", "ARRECADACAO",
                token(TENANT_A, "PREFEITO")).andExpect(status().isOk()).andExpect(jsonPath("$.importadas").value(1));

        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.receitas[0].lancadoMes").value(390.0))
                .andExpect(jsonPath("$.lancadoVsArrecadado.inadimplenciaPct").value(50.3));
    }
}
