package br.com.aetos.sig.executivo;

import br.com.aetos.sig.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class TemaELrfApiIntegrationTest extends IntegrationTestBase {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private LrfApuracaoRepository apuracoes;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt()
                .jwt(j -> j.claim("email", "maria@teste.gov.br").claim("roles", List.of(papeis))
                        .claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(
                        java.util.Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private void definirTema(UUID tenant, String json) {
        adminJdbc().update("UPDATE tenant SET config = ?::jsonb WHERE id = ?", json, tenant);
    }

    private void apurar(UUID tenant, LocalDate competencia, String rcl, String despesa) {
        comoTenantVoid(tenant, () -> {
            LrfApuracaoMensal a = new LrfApuracaoMensal();
            a.setCompetencia(competencia);
            a.setRcl12m(new BigDecimal(rcl));
            a.setDespesaPessoal12m(new BigDecimal(despesa));
            a.setFonte("teste");
            apuracoes.saveAndFlush(a);
        });
    }

    // ---------------------------------------------------------------- GET /api/v1/tenant/tema

    @Test
    @DisplayName("Tema por dominio e PUBLICO: serve a tela de login sem token")
    void temaPublicoPorDominio() throws Exception {
        definirTema(TENANT_A, """
                {"tema": {"brasaoUrl": "https://cdn.rosario.gov.br/brasao.png",
                          "corPrimaria": "#0F766E", "corSecundaria": "#b45309"}}""");

        mvc.perform(get("/api/v1/tenant/tema").param("dominio", "rosario"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("public")))
                .andExpect(jsonPath("$.nome").value("Prefeitura de Rosario"))
                .andExpect(jsonPath("$.brasaoUrl").value("https://cdn.rosario.gov.br/brasao.png"))
                .andExpect(jsonPath("$.cores.primaria").value("#0f766e"))
                .andExpect(jsonPath("$.cores.secundaria").value("#b45309"))
                .andExpect(jsonPath("$.id").doesNotExist())      // nada interno vaza na rota publica
                .andExpect(jsonPath("$.cnpj").doesNotExist());
    }

    @Test
    @DisplayName("Dominio desconhecido ou malformado: 404")
    void dominioInexistente() throws Exception {
        mvc.perform(get("/api/v1/tenant/tema").param("dominio", "naoexiste")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/tenant/tema").param("dominio", "ro'; drop table tenant;--")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Tema sem cor valida ou com brasao perigoso e saneado")
    void temaESaneado() throws Exception {
        definirTema(TENANT_A, """
                {"tema": {"brasaoUrl": "javascript:alert(1)", "corPrimaria": "url(http://x)", "corSecundaria": "red"}}""");

        mvc.perform(get("/api/v1/tenant/tema").param("dominio", "rosario"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.brasaoUrl").doesNotExist())
                .andExpect(jsonPath("$.cores.primaria").value("#1e3a5f"))   // padrao
                .andExpect(jsonPath("$.cores.secundaria").doesNotExist());
    }

    @Test
    @DisplayName("Municipio sem tema configurado devolve o padrao")
    void semTemaConfigurado() throws Exception {
        mvc.perform(get("/api/v1/tenant/tema").param("dominio", "saoluis"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Prefeitura de Sao Luis"))
                .andExpect(jsonPath("$.cores.primaria").value("#1e3a5f"));
    }

    @Test
    @DisplayName("Municipio inativo nao tem tela de login")
    void municipioInativo() throws Exception {
        adminJdbc().update("UPDATE tenant SET ativo = false WHERE id = ?", TENANT_A);

        mvc.perform(get("/api/v1/tenant/tema").param("dominio", "rosario")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Sem dominio, o tema exige login e traz o do municipio do token")
    void temaDoTenantAutenticado() throws Exception {
        definirTema(TENANT_B, "{\"tema\": {\"corPrimaria\": \"#7c3aed\"}}");

        mvc.perform(get("/api/v1/tenant/tema")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/tenant/tema").with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nome").value("Prefeitura de Sao Luis"))
                .andExpect(jsonPath("$.cores.primaria").value("#7c3aed"));
    }

    // ---------------------------------------------------------------- GET /api/v1/executivo/lrf

    @Test
    @DisplayName("LRF: calcula percentual, nivel e folga a partir da ultima apuracao")
    void lrfDaUltimaApuracao() throws Exception {
        apurar(TENANT_A, LocalDate.of(2026, 8, 1), "90000000.00", "40000000.00");
        apurar(TENANT_A, LocalDate.of(2026, 9, 1), "100000000.00", "52000000.00");   // a mais recente

        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.competencia").value("2026-09-01"))
                .andExpect(jsonPath("$.percentualPessoal").value(52.0))
                .andExpect(jsonPath("$.limitePct").value(54.0))
                .andExpect(jsonPath("$.alertaPct").value(90.0))
                .andExpect(jsonPath("$.prudencialPct").value(95.0))
                .andExpect(jsonPath("$.nivel").value("PRUDENCIAL"))
                .andExpect(jsonPath("$.rcl12m").value(100000000.0))
                .andExpect(jsonPath("$.folgaReais").value(2000000.0));   // 54% de 100 mi - 52 mi
    }

    @Test
    @DisplayName("LRF acima de 54%: nivel EXCEDIDO e folga negativa")
    void lrfExcedida() throws Exception {
        apurar(TENANT_A, LocalDate.of(2026, 9, 1), "100000000.00", "55200000.00");

        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.nivel").value("EXCEDIDO"))
                .andExpect(jsonPath("$.folgaReais").value(-1200000.0));
    }

    @Test
    @DisplayName("LRF respeita o limite configurado do municipio")
    void lrfComLimiteDoMunicipio() throws Exception {
        adminJdbc().update("UPDATE tenant SET lrf_limite_pessoal_pct = 50 WHERE id = ?", TENANT_A);
        apurar(TENANT_A, LocalDate.of(2026, 9, 1), "100000000.00", "50500000.00");

        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.nivel").value("EXCEDIDO"))
                .andExpect(jsonPath("$.limitePct").value(50.0));
    }

    @Test
    @DisplayName("LRF e isolada por municipio: um municipio nunca ve a apuracao do outro")
    void lrfIsoladaPorMunicipio() throws Exception {
        apurar(TENANT_A, LocalDate.of(2026, 9, 1), "100000000.00", "52000000.00");

        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isNotFound());   // B nao tem apuracao propria
    }

    @Test
    @DisplayName("LRF sem apuracao: 404; sem papel adequado: 403")
    void lrfSemDadosOuSemPapel() throws Exception {
        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "FISCAL"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/executivo/lrf")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- ETag

    @Test
    @DisplayName("ETag no painel: segunda leitura com If-None-Match devolve 304 sem corpo")
    void etagDoPainel() throws Exception {
        apurar(TENANT_A, LocalDate.of(2026, 9, 1), "100000000.00", "52000000.00");

        String etag = mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"))
                .andReturn().getResponse().getHeader("ETag");

        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "PREFEITO")).header("If-None-Match", etag))
                .andExpect(status().isNotModified());

        // o dado mudou: o ETag muda e a resposta volta inteira
        apurar(TENANT_A, LocalDate.of(2026, 10, 1), "100000000.00", "53000000.00");
        mvc.perform(get("/api/v1/executivo/lrf").with(token(TENANT_A, "PREFEITO")).header("If-None-Match", etag))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("ETag so nas rotas do painel: as demais nao pagam o custo de bufferizar a resposta")
    void etagRestritoAoPainel() throws Exception {
        mvc.perform(get("/api/v1/contratos").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("ETag"));
        mvc.perform(get("/api/v1/contratos/alertas").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(header().exists("ETag"));
    }

    // ---------------------------------------------------------------- GET /api/v1/executivo/lrf/historico

    @Test
    @DisplayName("Historico da LRF: ate N meses, mais antigo primeiro, com percentual de pessoal sobre a RCL")
    void historicoLrfOrdenadoEPercentual() throws Exception {
        apurar(TENANT_A, LocalDate.of(2026, 9, 1), "1000000.00", "480000.00");
        apurar(TENANT_A, LocalDate.of(2026, 10, 1), "1000000.00", "500000.00");
        apurar(TENANT_A, LocalDate.of(2026, 11, 1), "1000000.00", "530000.00");

        mvc.perform(get("/api/v1/executivo/lrf/historico").param("meses", "12").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].competencia").value("2026-09-01"))
                .andExpect(jsonPath("$[0].percentualPessoal").value(48.0))
                .andExpect(jsonPath("$[2].competencia").value("2026-11-01"))
                .andExpect(jsonPath("$[2].percentualPessoal").value(53.0));

        mvc.perform(get("/api/v1/executivo/lrf/historico").param("meses", "2").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].competencia").value("2026-10-01"))
                .andExpect(jsonPath("$[1].competencia").value("2026-11-01"));
    }

    @Test
    @DisplayName("Historico da LRF: isola por tenant e so abre para os papeis do executivo")
    void historicoLrfIsoladoEComPapel() throws Exception {
        apurar(TENANT_A, LocalDate.of(2026, 11, 1), "1000000.00", "530000.00");

        mvc.perform(get("/api/v1/executivo/lrf/historico").with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mvc.perform(get("/api/v1/executivo/lrf/historico").with(token(TENANT_A, "FINANCEIRO")))
                .andExpect(status().isForbidden());
    }
}
