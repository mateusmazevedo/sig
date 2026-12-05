package br.com.aetos.sig.contrato;

import br.com.aetos.sig.IntegrationTestBase;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A API de ponta a ponta (filtros, @PreAuthorize, validacao, services, RLS e trigger) com o
 * PostgreSQL real do Testcontainers. O jwt() do spring-security-test entrega ao filtro de tenant
 * o mesmo JwtAuthenticationToken que o Keycloak produziria.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class ContratoApiIntegrationTest extends IntegrationTestBase {

    private static final String CNPJ_FORNECEDOR = "11222333000181";
    private static final LocalDate HOJE = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    // ---------------------------------------------------------------- seguranca e isolamento

    @Test
    @DisplayName("Sem token: 401")
    void semTokenRetorna401() throws Exception {
        mvc.perform(get("/api/v1/contratos")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Token valido sem a claim tenant_id: 403")
    void tokenSemTenantRetorna403() throws Exception {
        mvc.perform(get("/api/v1/contratos").with(token(null, "GESTOR_CONTRATO")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value("TENANT_AUSENTE"));
    }

    @Test
    @DisplayName("Papel insuficiente: 403")
    void papelInsuficienteRetorna403() throws Exception {
        mvc.perform(get("/api/v1/contratos").with(token(TENANT_A, "TERCEIRIZADA")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Contrato do tenant A e invisivel para o tenant B (404, nunca 200)")
    void contratoDeOutroTenantRetorna404() throws Exception {
        UUID id = criarContrato(TENANT_A, "001", 365, "SERVICO_CONTINUO", true, "joao.fiscal");

        mvc.perform(get("/api/v1/contratos/{id}", id).with(token(TENANT_B, "GESTOR_CONTRATO")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/contratos").with(token(TENANT_B, "GESTOR_CONTRATO")))
                .andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/contratos/{id}", id).with(token(TENANT_A, "GESTOR_CONTRATO")))
                .andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- validacao e regras

    @Test
    @DisplayName("Bean Validation: campos invalidos retornam 400 com a lista de erros")
    void corpoInvalidoRetorna400() throws Exception {
        Map<String, Object> corpo = contratoBody("002", 365, "SERVICO_CONTINUO", true, "joao.fiscal");
        corpo.put("valorInicial", -10);
        corpo.put("fornecedorCnpj", "123");

        mvc.perform(post("/api/v1/contratos").with(token(TENANT_A, "GESTOR_CONTRATO"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("VALIDACAO"))
                .andExpect(jsonPath("$.erros.length()").value(2));
    }

    @Test
    @DisplayName("Contrato duplicado no mesmo tenant: 409; o mesmo numero em outro tenant: 201")
    void numeroDuplicadoSoConflitaNoMesmoTenant() throws Exception {
        criarContrato(TENANT_A, "003", 365, "SERVICO_CONTINUO", true, "joao.fiscal");

        mvc.perform(post("/api/v1/contratos").with(token(TENANT_A, "GESTOR_CONTRATO"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(contratoBody("003", 365, "SERVICO_CONTINUO", true, "joao.fiscal"))))
                .andExpect(status().isConflict());

        criarContrato(TENANT_B, "003", 365, "SERVICO_CONTINUO", true, "joao.fiscal");
    }

    @Test
    @DisplayName("Aditivo acima de 25%: 422 LIMITE_ADITIVO_EXCEDIDO, com o saldo disponivel")
    void aditivoAcimaDoLimiteRetorna422() throws Exception {
        UUID id = criarContrato(TENANT_A, "004", 365, "SERVICO_CONTINUO", true, "joao.fiscal");   // valor 1.000.000,00

        postAditivo(id, "ACRESCIMO", "200000.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.contrato.acrescimoAcumulado").value(200000.00))
                .andExpect(jsonPath("$.contrato.valorAtual").value(1200000.00));

        postAditivo(id, "ACRESCIMO", "60000.00").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("LIMITE_ADITIVO_EXCEDIDO"))
                .andExpect(jsonPath("$.detalhes.saldoDisponivel").value(50000.00));

        // o excedente foi recusado e o aditivo anterior continua unico
        mvc.perform(get("/api/v1/contratos/{id}/aditivos", id).with(token(TENANT_A, "GESTOR_CONTRATO")))
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("GET /alertas conta contratos vigentes a vencer em 30/60/90 dias (cumulativo)")
    void alertasDeVencimento() throws Exception {
        criarContrato(TENANT_A, "A30", 20, "SERVICO_CONTINUO", false, null);    // vence em 20 dias
        criarContrato(TENANT_A, "A60", 50, "SERVICO_CONTINUO", false, null);    // 50 dias
        criarContrato(TENANT_A, "A90", 80, "SERVICO_CONTINUO", false, null);    // 80 dias
        criarContrato(TENANT_A, "LONGE", 300, "SERVICO_CONTINUO", false, null); // fora da janela
        criarContrato(TENANT_B, "B30", 10, "SERVICO_CONTINUO", false, null);    // outro tenant: nao entra

        mvc.perform(get("/api/v1/contratos/alertas").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ate30Dias").value(1))
                .andExpect(jsonPath("$.ate60Dias").value(2))
                .andExpect(jsonPath("$.ate90Dias").value(3))
                .andExpect(jsonPath("$.vencidosSemEncerramento").value(0));
    }

    // ---------------------------------------------------------------- comprovantes

    @Test
    @DisplayName("Fluxo: terceirizada envia, fiscal valida e a liberacao reflete as pendencias")
    void fluxoDoComprovante() throws Exception {
        UUID contrato = criarContrato(TENANT_A, "005", 365, "SERVICO_CONTINUO", true, "joao.fiscal");
        YearMonth competencia = YearMonth.from(HOJE.minusMonths(1));

        String respostaEnvio = mvc.perform(put(urlComprovante(contrato, competencia, "FGTS"))
                        .with(tokenTerceirizada(TENANT_A, CNPJ_FORNECEDOR, "empresa.limpeza"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(envio())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ENVIADO"))
                .andReturn().getResponse().getContentAsString();
        String comprovanteId = JsonPath.read(respostaEnvio, "$.id");

        mvc.perform(post("/api/v1/comprovantes/{id}/validar", comprovanteId)
                        .with(tokenDe(TENANT_A, "joao.fiscal", "FISCAL")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDADO"));

        mvc.perform(get("/api/v1/comprovantes/liberacao")
                        .param("contratoId", contrato.toString()).param("competencia", competencia.toString())
                        .with(tokenDe(TENANT_A, "ana.financeiro", "FINANCEIRO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendentes.length()").value(2))   // GFIP e INSS ainda faltam
                .andExpect(jsonPath("$.modo").value("ALERTA"));
    }

    @Test
    @DisplayName("Terceirizada nao envia comprovante de contrato de outra empresa: 403")
    void terceirizadaNaoMexeEmContratoAlheio() throws Exception {
        UUID contrato = criarContrato(TENANT_A, "006", 365, "SERVICO_CONTINUO", true, "joao.fiscal");

        mvc.perform(put(urlComprovante(contrato, YearMonth.from(HOJE.minusMonths(1)), "GFIP"))
                        .with(tokenTerceirizada(TENANT_A, "99888777000166", "outra.empresa"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(envio())))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Fiscal diferente do designado nao valida: 403")
    void soOFiscalDesignadoValida() throws Exception {
        UUID contrato = criarContrato(TENANT_A, "007", 365, "SERVICO_CONTINUO", true, "joao.fiscal");
        String resposta = mvc.perform(put(urlComprovante(contrato, YearMonth.from(HOJE.minusMonths(1)), "INSS"))
                        .with(tokenTerceirizada(TENANT_A, CNPJ_FORNECEDOR, "empresa.limpeza"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(envio())))
                .andReturn().getResponse().getContentAsString();

        mvc.perform(post("/api/v1/comprovantes/{id}/validar", (String) JsonPath.read(resposta, "$.id"))
                        .with(tokenDe(TENANT_A, "outro.fiscal", "FISCAL")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Competencia futura ou fora da vigencia: 422")
    void competenciaInvalidaRetorna422() throws Exception {
        UUID contrato = criarContrato(TENANT_A, "008", 365, "SERVICO_CONTINUO", true, "joao.fiscal");

        mvc.perform(put(urlComprovante(contrato, YearMonth.from(HOJE.plusMonths(2)), "FGTS"))
                        .with(tokenTerceirizada(TENANT_A, CNPJ_FORNECEDOR, "empresa.limpeza"))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(envio())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("COMPETENCIA_FUTURA"));
    }

    @Test
    @DisplayName("Financeiro consulta os comprovantes (leitura), mas nao valida nem rejeita: 403")
    void financeiroConsultaSemAtestar() throws Exception {
        UUID contrato = criarContrato(TENANT_A, "009", 365, "SERVICO_CONTINUO", true, "joao.fiscal");
        YearMonth competencia = YearMonth.from(HOJE.minusMonths(1));

        mvc.perform(post("/api/v1/comprovantes/competencias").with(token(TENANT_A, "GESTOR_CONTRATO"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("contratoId", contrato.toString(),
                                "competencia", competencia.toString()))))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/comprovantes")
                        .param("contratoId", contrato.toString()).param("competencia", competencia.toString())
                        .with(tokenDe(TENANT_A, "ana.financeiro", "FINANCEIRO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));

        mvc.perform(post("/api/v1/comprovantes/{id}/validar", UUID.randomUUID())
                        .with(tokenDe(TENANT_A, "ana.financeiro", "FINANCEIRO")))
                .andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- utilitarios

    /** Faz as vezes do JWT do Keycloak: claims tenant_id, preferred_username e realm_access.roles. */
    private RequestPostProcessor token(UUID tenant, String... papeis) {
        return tokenDe(tenant, "maria.gestora", papeis);
    }

    /** O gestor de contrato atua numa secretaria so: aqui, a SEMAD do municipio (criada sob demanda). */
    private RequestPostProcessor tokenDe(UUID tenant, String usuario, String... papeis) {
        UUID secretaria = tenant != null && List.of(papeis).contains("GESTOR_CONTRATO")
                ? br.com.aetos.sig.fiscal.FiscalTestDados.secretaria(adminJdbc(), tenant, "SEMAD", "Secretaria de Administracao")
                : null;
        return jwt()
                .jwt(j -> {
                    j.claim("email", usuario);
                    j.claim("roles", List.of(papeis));
                    if (tenant != null) j.claim("tenant_id", tenant.toString());
                    if (secretaria != null) j.claim("secretaria_id", secretaria.toString());
                })
                .authorities(AuthorityUtils.createAuthorityList(
                        java.util.Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private static RequestPostProcessor tokenTerceirizada(UUID tenant, String cnpj, String usuario) {
        return jwt()
                .jwt(j -> j.claim("email", usuario)
                        .claim("roles", List.of("TERCEIRIZADA"))
                        .claim("fornecedor_cnpj", cnpj)
                        .claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList("ROLE_TERCEIRIZADA"));
    }

    private UUID criarContrato(UUID tenant, String numero, int diasAteVencer, String tipo, boolean maoDeObra,
                               String fiscal) throws Exception {
        String corpo = mvc.perform(post("/api/v1/contratos").with(token(tenant, "GESTOR_CONTRATO"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(contratoBody(numero, diasAteVencer, tipo, maoDeObra, fiscal))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(corpo, "$.id"));
    }

    /** Contrato que comecou ha ~11 meses e termina daqui a diasAteVencer dias. Valor: 1.000.000,00. */
    private Map<String, Object> contratoBody(String numero, int diasAteVencer, String tipo, boolean maoDeObra,
                                             String fiscal) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("numero", numero);
        m.put("ano", HOJE.getYear());
        m.put("modalidade", "PREGAO");
        m.put("objeto", "Servicos de limpeza e conservacao");
        m.put("tipoObjeto", tipo);
        m.put("maoDeObraDedicada", maoDeObra);
        m.put("secretariaCodigo", "SEMAD");
        m.put("secretariaNome", "Secretaria de Administracao");
        m.put("fornecedorCnpj", CNPJ_FORNECEDOR);
        m.put("fornecedorRazaoSocial", "Limpeza Modelo Ltda");
        m.put("valorInicial", "1000000.00");
        m.put("dataAssinatura", HOJE.minusMonths(11).toString());
        m.put("vigenciaInicio", HOJE.minusMonths(11).toString());
        m.put("vigenciaFimOriginal", HOJE.plusDays(diasAteVencer).toString());
        m.put("fiscalUsuario", fiscal);
        return m;
    }

    private org.springframework.test.web.servlet.ResultActions postAditivo(UUID contrato, String tipo, String valor)
            throws Exception {
        Map<String, Object> corpo = Map.of("tipo", tipo, "valorVariacao", valor, "justificativa", "Ampliacao do escopo");
        return mvc.perform(post("/api/v1/contratos/{id}/aditivos", contrato)
                .with(token(TENANT_A, "GESTOR_CONTRATO"))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo)));
    }

    private static String urlComprovante(UUID contrato, YearMonth competencia, String tipo) {
        return "/api/v1/comprovantes/contratos/" + contrato + "/competencias/" + competencia + "/" + tipo;
    }

    private static Map<String, Object> envio() {
        return Map.of(
                "numeroDocumento", "DOC-123",
                "valorRecolhido", "18500.40",
                "qtdColaboradores", 42,
                "arquivoUri", "s3://sig-docs/rosario/comprovante.pdf",
                "arquivoNome", "comprovante.pdf",
                "arquivoHashSha256", "a".repeat(64));
    }
}
