package br.com.aetos.sig.fiscal;

import br.com.aetos.sig.IntegrationTestBase;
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

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/v1/fiscal/...: papeis, isolamento entre municipios, competencia e estado vazio. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class FiscalApiIntegrationTest extends IntegrationTestBase {

    private static final LocalDate NOV = LocalDate.of(2026, 11, 1);
    private static final LocalDate OUT = LocalDate.of(2026, 10, 1);
    private static final List<String> ROTAS = List.of("/api/v1/fiscal/arrecadacao",
            "/api/v1/fiscal/execucao-orcamentaria", "/api/v1/fiscal/folha-de-pagamento");

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt()
                .jwt(j -> j.claim("email", "gestor@teste.gov.br").claim("roles", List.of(papeis))
                        .claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(
                        Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    @Test
    @DisplayName("os quatro papeis de gestao e fiscalizacao leem os tres modulos (secretario: so a sua secretaria, sem arrecadacao)")
    void papeisPermitidos() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);
        for (String papel : List.of("PREFEITO", "FINANCEIRO", "CONTROLE_INTERNO")) {
            for (String rota : ROTAS) {
                mvc.perform(get(rota).with(token(TENANT_A, papel))).andExpect(status().isOk());
            }
        }
    }

    @Test
    @DisplayName("papel fora da lista recebe 403 e sem login recebe 401, nos tres modulos")
    void papeisNegados() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);
        for (String rota : ROTAS) {
            mvc.perform(get(rota).with(token(TENANT_A, "GESTOR_CONTRATO"))).andExpect(status().isForbidden());
            mvc.perform(get(rota).with(token(TENANT_A, "FISCAL"))).andExpect(status().isForbidden());
            mvc.perform(get(rota)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    @DisplayName("arrecadacao: cada municipio recebe so os proprios numeros")
    void arrecadacaoIsolaMunicipios() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);
        FiscalTestDados.semear(adminJdbc(), TENANT_B, NOV, 999);

        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.competencia").value("2026-11-01"))
                .andExpect(jsonPath("$.receitas.length()").value(1))
                .andExpect(jsonPath("$.receitas[0].arrecadadoMes").value(100))
                .andExpect(jsonPath("$.caixa[0].saldo").value(100))
                .andExpect(jsonPath("$.caixa[0].vinculado").value(false))
                .andExpect(jsonPath("$.obrigacoesAPagar").value(100));
        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_B, "FINANCEIRO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.receitas[0].arrecadadoMes").value(999))
                .andExpect(jsonPath("$.obrigacoesAPagar").value(999));
    }

    @Test
    @DisplayName("execucao orcamentaria: estagios da despesa e minimos constitucionais do municipio")
    void execucao() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);
        FiscalTestDados.semear(adminJdbc(), TENANT_B, NOV, 999);

        mvc.perform(get("/api/v1/fiscal/execucao-orcamentaria").with(token(TENANT_A, "CONTROLE_INTERNO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretarias[0].secretaria").value("Educacao"))
                .andExpect(jsonPath("$.secretarias[0].dotacaoAtualizada").value(1000))
                .andExpect(jsonPath("$.secretarias[0].empenhado").value(200))
                .andExpect(jsonPath("$.secretarias[0].pago").value(100))
                .andExpect(jsonPath("$.minimos[0].minimoPct").value(25))
                .andExpect(jsonPath("$.minimos[0].aplicadoPct").value(27.4));
    }

    @Test
    @DisplayName("folha: agregados do municipio e percentual de pessoal vindo da apuracao da LRF")
    void folhaComPessoalDaLrf() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);
        adminJdbc().update("""
                INSERT INTO lrf_apuracao_mensal (tenant_id, competencia, rcl_12m, despesa_pessoal_12m, fonte)
                VALUES (?, ?, 1000000.00, 480000.00, 'teste')""", TENANT_A, NOV);

        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretarias[0].servidores").value(100))
                .andExpect(jsonPath("$.vinculos[0].vinculo").value("Efetivos"))
                .andExpect(jsonPath("$.pessoal.percentual").value(48.0))
                .andExpect(jsonPath("$.pessoal.limitePct").value(54.0))
                .andExpect(jsonPath("$.pessoal.alertaPct").value(48.6))
                .andExpect(jsonPath("$.pessoal.prudencialPct").value(51.3));
    }

    @Test
    @DisplayName("folha sem apuracao da LRF: pessoal fica nulo, o resto da folha continua")
    void folhaSemLrf() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);
        mvc.perform(get("/api/v1/fiscal/folha-de-pagamento").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pessoal").doesNotExist())
                .andExpect(jsonPath("$.secretarias.length()").value(1));
    }

    @Test
    @DisplayName("sem competencia vale a mais recente; com competencia vale a pedida")
    void competencia() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, OUT, 50);
        FiscalTestDados.semear(adminJdbc(), TENANT_A, NOV, 100);

        mvc.perform(get("/api/v1/fiscal/arrecadacao").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.competencia").value("2026-11-01"))
                .andExpect(jsonPath("$.receitas[0].arrecadadoMes").value(100));
        mvc.perform(get("/api/v1/fiscal/arrecadacao").param("competencia", "2026-10").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.competencia").value("2026-10-01"))
                .andExpect(jsonPath("$.receitas[0].arrecadadoMes").value(50));
    }

    @Test
    @DisplayName("sem dados no municipio (ou na competencia pedida): 404, sem vazar o dado do vizinho")
    void semDados() throws Exception {
        FiscalTestDados.semear(adminJdbc(), TENANT_B, NOV, 999);
        for (String rota : ROTAS) {
            mvc.perform(get(rota).with(token(TENANT_A, "PREFEITO"))).andExpect(status().isNotFound());
            mvc.perform(get(rota).param("competencia", "2026-11").with(token(TENANT_A, "PREFEITO")))
                    .andExpect(status().isNotFound());
        }
    }
}
