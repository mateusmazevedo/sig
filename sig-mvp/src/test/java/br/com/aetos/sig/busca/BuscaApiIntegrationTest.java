package br.com.aetos.sig.busca;

import br.com.aetos.sig.IntegrationTestBase;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Busca global: achar o que o papel ja ve, nada alem disso, nunca de outro municipio. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class BuscaApiIntegrationTest extends IntegrationTestBase {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("email", "t@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant == null ? null : tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private void criarContrato(UUID tenant, String numero, String fornecedor) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("numero", numero);
        m.put("ano", LocalDate.now().getYear());
        m.put("modalidade", "PREGAO");
        m.put("objeto", "Servicos de jardinagem urbana");
        m.put("tipoObjeto", "SERVICO_CONTINUO");
        m.put("maoDeObraDedicada", false);
        m.put("secretariaCodigo", "SEMOB");
        m.put("secretariaNome", "Secretaria de Obras");
        m.put("fornecedorCnpj", "11222333000181");
        m.put("fornecedorRazaoSocial", fornecedor);
        m.put("valorInicial", "500000.00");
        m.put("dataAssinatura", LocalDate.now().minusMonths(2).toString());
        m.put("vigenciaInicio", LocalDate.now().minusMonths(2).toString());
        m.put("vigenciaFimOriginal", LocalDate.now().plusMonths(10).toString());
        java.util.UUID secretaria = br.com.aetos.sig.fiscal.FiscalTestDados.secretaria(adminJdbc(), tenant, "SEMOB", "Secretaria de Obras");
        var gestor = jwt().jwt(j -> j.claim("email", "gestor@teste.gov.br").claim("roles", List.of("GESTOR_CONTRATO"))
                        .claim("tenant_id", tenant.toString()).claim("secretaria_id", secretaria.toString()))
                .authorities(AuthorityUtils.createAuthorityList("ROLE_GESTOR_CONTRATO"));
        mvc.perform(post("/api/v1/contratos").with(gestor)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(m)))
                .andExpect(status().isCreated());
    }

    @Test
    void achaContratoPeloFornecedorEAbreAROta() throws Exception {
        criarContrato(TENANT_A, "077", "Jardins Verdes Ltda");
        mvc.perform(get("/api/v1/busca").param("q", "jardins verdes").with(token(TENANT_A, "GESTOR_CONTRATO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tipo").value("CONTRATO"))
                .andExpect(jsonPath("$[0].rota").value(org.hamcrest.Matchers.startsWith("/contratos/")));
    }

    @Test
    void achaPeloCnpjSoDigitos() throws Exception {
        criarContrato(TENANT_A, "078", "Outra Empresa Ltda");
        mvc.perform(get("/api/v1/busca").param("q", "11.222.333/0001-81").with(token(TENANT_A, "GESTOR_CONTRATO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tipo").value("CONTRATO"));
    }

    @Test
    void outroMunicipioNaoVe() throws Exception {
        criarContrato(TENANT_A, "079", "Sigilo Municipal Ltda");
        mvc.perform(get("/api/v1/busca").param("q", "sigilo municipal").with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(0)));
    }

    @Test
    void financeiroNaoVeContratos() throws Exception {
        criarContrato(TENANT_A, "080", "Restrito Ltda");
        mvc.perform(get("/api/v1/busca").param("q", "restrito").with(token(TENANT_A, "FINANCEIRO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.tipo=='CONTRATO')]").doesNotExist());
    }

    @Test
    void fornecedorNaoBusca() throws Exception {
        mvc.perform(get("/api/v1/busca").param("q", "jardins").with(token(TENANT_A, "TERCEIRIZADA")))
                .andExpect(status().isForbidden());
    }

    @Test
    void termoCurtoERecusado() throws Exception {
        mvc.perform(get("/api/v1/busca").param("q", "a").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("BUSCA_CURTA"));
    }

    @Test
    void curingaNaoViraCoringaDeSQL() throws Exception {
        criarContrato(TENANT_A, "081", "Coringa Ltda");
        mvc.perform(get("/api/v1/busca").param("q", "%%").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(0)));
    }
}
