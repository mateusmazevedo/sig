package br.com.aetos.sig.escalonamento;

import br.com.aetos.sig.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class AlertasAntiGavetaApiIntegrationTest extends IntegrationTestBase {

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt()
                .jwt(j -> j.claim("email", "gestor@teste.gov.br").claim("roles", List.of(papeis))
                        .claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(
                        java.util.Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    @Test
    @DisplayName("painel do prefeito le os alertas do proprio municipio")
    void prefeitoLe() throws Exception {
        mvc.perform(get("/api/v1/escalonamento/alertas").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processosTravados").value(0))
                .andExpect(jsonPath("$.cobrancas24h").value(0))
                .andExpect(jsonPath("$.aguardandoEntrega").value(0))
                .andExpect(jsonPath("$.itens").isEmpty())
                .andExpect(jsonPath("$.geradoEm").exists());
    }

    @Test
    @DisplayName("resumo (LGPD): so contagens, sem nenhum campo nominal, pode ir ao cache do service worker")
    void resumoETodoAgregado() throws Exception {
        mvc.perform(get("/api/v1/escalonamento/resumo").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processosTravados").value(0))
                .andExpect(jsonPath("$.cobrancas24h").value(0))
                .andExpect(jsonPath("$.aguardandoEntrega").value(0))
                .andExpect(jsonPath("$.geradoEm").exists())
                .andExpect(jsonPath("$.itens").doesNotExist())
                .andExpect(jsonPath("$.numero").doesNotExist());
    }

    @Test
    @DisplayName("resumo: papel sem acesso ao painel recebe 403")
    void resumoRestritoAoPainel() throws Exception {
        mvc.perform(get("/api/v1/escalonamento/resumo").with(token(TENANT_A, "GESTOR_CONTRATO")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("papel sem acesso ao painel: 403, mesmo autenticado")
    void gestorNaoLe() throws Exception {
        mvc.perform(get("/api/v1/escalonamento/alertas").with(token(TENANT_A, "GESTOR_CONTRATO")))
                .andExpect(status().isForbidden());
    }
}
