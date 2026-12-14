package br.com.aetos.sig.patrimonio;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.fiscal.FiscalTestDados;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Patrimonio: transferencia e baixa por movimentacao, guarda no banco, bem baixado trancado, append-only e papeis. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class PatrimonioIntegrationTest extends IntegrationTestBase {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate app;
    @Autowired private ObjectMapper json;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("email", "patr@teste.gov.br")
                        .claim("username", "patr@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private String cadastrar(UUID sec, String tombo) throws Exception {
        ResultActions r = mvc.perform(post("/api/v1/patrimonio/bens").contentType(APPLICATION_JSON).with(token(TENANT_A, "ADMIN_LOCAL"))
                .content("{\"tombamento\":\"%s\",\"descricao\":\"Computador de mesa\",\"categoria\":\"Informatica\","
                        .formatted(tombo)
                        + "\"valorAquisicao\":3500.00,\"dataAquisicao\":\"2026-03-10\",\"secretariaId\":\"" + sec + "\",\"localFisico\":\"Sala 2\"}"))
                .andExpect(status().isCreated());
        JsonNode n = json.readTree(r.andReturn().getResponse().getContentAsString());
        return n.get("id").asText();
    }

    private ResultActions mover(String bem, String corpo) throws Exception {
        return mvc.perform(post("/api/v1/patrimonio/bens/" + bem + "/movimentos").contentType(APPLICATION_JSON)
                .with(token(TENANT_A, "FINANCEIRO")).content(corpo));
    }

    @Test
    void transferencia_muda_o_responsavel_e_registra_origem_e_destino() throws Exception {
        UUID origem = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "OR" + tag(), "Origem " + tag());
        UUID destino = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "DS" + tag(), "Destino " + tag());
        String bem = cadastrar(origem, "TMB-" + tag());

        mover(bem, "{\"tipo\":\"TRANSFERENCIA\",\"paraSecretariaId\":\"" + destino + "\",\"motivo\":\"Remanejamento da equipe\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.deSecretariaId").value(origem.toString()))
                .andExpect(jsonPath("$.paraSecretariaId").value(destino.toString()));

        mvc.perform(get("/api/v1/patrimonio/bens/" + bem).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secretariaId").value(destino.toString()));
    }

    @Test
    void transferir_para_a_mesma_secretaria_e_recusado() throws Exception {
        UUID sec = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "MS" + tag(), "Mesma " + tag());
        String bem = cadastrar(sec, "TMB-" + tag());
        mover(bem, "{\"tipo\":\"TRANSFERENCIA\",\"paraSecretariaId\":\"" + sec + "\",\"motivo\":\"Nada muda aqui\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("DESTINO_IGUAL_ORIGEM"));
    }

    @Test
    void bem_baixado_nao_recebe_nova_movimentacao_e_sua_situacao_so_muda_por_movimento() throws Exception {
        UUID sec = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "BX" + tag(), "Baixa " + tag());
        UUID outra = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "OU" + tag(), "Outra " + tag());
        String bem = cadastrar(sec, "TMB-" + tag());

        mover(bem, "{\"tipo\":\"BAIXA\",\"motivo\":\"Inservivel apos perda de uso\"}").andExpect(status().isCreated());
        mover(bem, "{\"tipo\":\"TRANSFERENCIA\",\"paraSecretariaId\":\"" + outra + "\",\"motivo\":\"Tentativa depois da baixa\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("BEM_BAIXADO"));

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                app.update("UPDATE pat_bem SET situacao = 'EM_USO' WHERE id = ?", UUID.fromString(bem))))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void localizacao_nao_muda_por_update_direto_e_movimentacao_nao_e_alterada() throws Exception {
        UUID sec = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "DU" + tag(), "Direto " + tag());
        UUID outra = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "DV" + tag(), "Direta " + tag());
        String bem = cadastrar(sec, "TMB-" + tag());
        mover(bem, "{\"tipo\":\"TRANSFERENCIA\",\"paraSecretariaId\":\"" + outra + "\",\"motivo\":\"Movimento legitimo\"}")
                .andExpect(status().isCreated());

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                app.update("UPDATE pat_bem SET secretaria_id = ? WHERE id = ?", sec, UUID.fromString(bem))))
                .isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("so mudam por movimentacao");

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                app.update("UPDATE pat_movimentacao SET motivo = 'alterado' WHERE bem_id = ?", UUID.fromString(bem))))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void papel_sem_permissao_nao_cadastra_e_outro_municipio_nao_ve_o_bem() throws Exception {
        UUID sec = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "PP" + tag(), "Papel " + tag());
        String bem = cadastrar(sec, "TMB-" + tag());

        mvc.perform(post("/api/v1/patrimonio/bens").contentType(APPLICATION_JSON).with(token(TENANT_A, "GESTOR_CONTRATO"))
                .content("{\"tombamento\":\"X\",\"descricao\":\"Y\",\"valorAquisicao\":1,\"dataAquisicao\":\"2026-01-01\",\"secretariaId\":\"" + sec + "\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/patrimonio/bens/" + bem).with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/patrimonio/bens").with(token(TENANT_A, "FISCAL")))
                .andExpect(status().isForbidden());
    }

    private static String tag() {
        return Long.toString(System.nanoTime() % 1_000_000);
    }
}
