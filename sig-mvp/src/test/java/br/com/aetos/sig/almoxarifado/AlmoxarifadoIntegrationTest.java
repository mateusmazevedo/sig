package br.com.aetos.sig.almoxarifado;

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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Almoxarifado: saldo pela soma, saida nunca abaixo de zero (banco), append-only, papeis e isolamento. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class AlmoxarifadoIntegrationTest extends IntegrationTestBase {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate app;
    @Autowired private ObjectMapper json;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("email", "almox@teste.gov.br")
                        .claim("username", "almox@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private ResultActions criarItem(UUID tenant, String papel, String codigo, String minimo) throws Exception {
        return mvc.perform(post("/api/v1/almoxarifado/itens").contentType(APPLICATION_JSON).with(token(tenant, papel))
                .content("{\"codigo\":\"%s\",\"descricao\":\"Papel A4\",\"unidade\":\"RESMA\",\"categoria\":\"Escritorio\",\"estoqueMinimo\":%s}"
                        .formatted(codigo, minimo)));
    }

    private ResultActions movimentar(UUID tenant, String itemId, String corpo) throws Exception {
        return mvc.perform(post("/api/v1/almoxarifado/itens/" + itemId + "/movimentos").contentType(APPLICATION_JSON)
                .with(token(tenant, "FINANCEIRO")).content(corpo));
    }

    private String idDoCorpo(ResultActions r) throws Exception {
        JsonNode n = json.readTree(r.andReturn().getResponse().getContentAsString());
        return n.get("id").asText();
    }

    @Test
    void saldo_e_a_soma_das_movimentacoes_e_a_saida_nao_deixa_negativo() throws Exception {
        UUID sec = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "ALM" + tag(), "Almox " + tag());
        String item = idDoCorpo(criarItem(TENANT_A, "FINANCEIRO", "PAP" + tag(), "5").andExpect(status().isCreated()));

        movimentar(TENANT_A, item, "{\"tipo\":\"ENTRADA\",\"quantidade\":10}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.saldoApos").value(10));
        movimentar(TENANT_A, item, "{\"tipo\":\"SAIDA\",\"quantidade\":4,\"secretariaId\":\"" + sec + "\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.saldoApos").value(6));

        mvc.perform(get("/api/v1/almoxarifado/itens/" + item).with(token(TENANT_A, "FINANCEIRO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saldo").value(6));

        movimentar(TENANT_A, item, "{\"tipo\":\"SAIDA\",\"quantidade\":7,\"secretariaId\":\"" + sec + "\"}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("MOVIMENTO_RECUSADO"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Saldo insuficiente: disponivel 6, solicitado 7")));
    }

    @Test
    void saida_exige_secretaria_requisitante() throws Exception {
        String item = idDoCorpo(criarItem(TENANT_A, "FINANCEIRO", "SEC" + tag(), "0").andExpect(status().isCreated()));
        movimentar(TENANT_A, item, "{\"tipo\":\"ENTRADA\",\"quantidade\":3}").andExpect(status().isCreated());
        movimentar(TENANT_A, item, "{\"tipo\":\"SAIDA\",\"quantidade\":1}")
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("SECRETARIA_OBRIGATORIA"));
    }

    @Test
    void movimentacao_nao_pode_ser_alterada_nem_apagada_pelo_app() throws Exception {
        String item = idDoCorpo(criarItem(TENANT_A, "FINANCEIRO", "IMU" + tag(), "0").andExpect(status().isCreated()));
        movimentar(TENANT_A, item, "{\"tipo\":\"ENTRADA\",\"quantidade\":2}").andExpect(status().isCreated());

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                app.update("UPDATE almox_movimentacao SET quantidade = 999 WHERE item_id = ?", UUID.fromString(item))))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                app.update("DELETE FROM almox_movimentacao WHERE item_id = ?", UUID.fromString(item))))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void alertas_listam_so_itens_no_minimo_ou_abaixo() throws Exception {
        String codigo = "ALR" + tag();
        String item = idDoCorpo(criarItem(TENANT_A, "FINANCEIRO", codigo, "5").andExpect(status().isCreated()));
        movimentar(TENANT_A, item, "{\"tipo\":\"ENTRADA\",\"quantidade\":3}").andExpect(status().isCreated());

        mvc.perform(get("/api/v1/almoxarifado/alertas").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.codigo == '" + codigo + "')].abaixoDoMinimo").value(org.hamcrest.Matchers.hasItem(true)));
    }

    @Test
    void papel_fora_da_lista_nao_le_nem_opera_e_outro_municipio_nao_ve_o_item() throws Exception {
        String item = idDoCorpo(criarItem(TENANT_A, "FINANCEIRO", "ISO" + tag(), "0").andExpect(status().isCreated()));

        mvc.perform(get("/api/v1/almoxarifado/itens").with(token(TENANT_A, "FISCAL"))).andExpect(status().isForbidden());
        criarItem(TENANT_A, "SECRETARIO", "NEG" + tag(), "0").andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/almoxarifado/itens/" + item).with(token(TENANT_B, "FINANCEIRO")))
                .andExpect(status().isNotFound());
    }

    private static String tag() {
        return Long.toString(System.nanoTime() % 1_000_000);
    }
}
