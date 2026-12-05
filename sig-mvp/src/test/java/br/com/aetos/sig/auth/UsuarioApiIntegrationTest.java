package br.com.aetos.sig.auth;

import br.com.aetos.sig.IntegrationTestBase;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gestao de acessos de ponta a ponta, com tokens REAIS emitidos pelo login e o PostgreSQL real.
 * O que se prova: permissao por perfil, isolamento por municipio, regras de negocio, RFC 7807 e que as
 * senhas provisorias de fato funcionam (ou deixam de funcionar) no login.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class UsuarioApiIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "Senha-forte-123";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    private UUID adminA;
    private String tokenAdminA;

    @BeforeEach
    void admins() throws Exception {
        adminA = criarUsuario(TENANT_A, "admin@rosario.gov.br", SENHA, null, "ADMIN_LOCAL");
        tokenAdminA = token("rosario", "admin@rosario.gov.br", SENHA);
    }

    // ---------------------------------------------------------------- utilitarios

    private ResultActions login(String dominio, String email, String senha) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("dominio", dominio, "email", email, "senha", senha))));
    }

    private String token(String dominio, String email, String senha) throws Exception {
        String corpo = login(dominio, email, senha).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(corpo, "$.accessToken");
    }

    private ResultActions criar(String token, String nome, String email, List<String> perfis, String cnpj) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("nome", nome);
        corpo.put("email", email);
        corpo.put("perfis", perfis);
        if (cnpj != null) corpo.put("fornecedorCnpj", cnpj);
        return mvc.perform(post("/api/v1/usuarios").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo)));
    }

    private ResultActions criarComSecretaria(String token, String email, List<String> perfis, UUID secretariaId) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("nome", "Fulano de Tal");
        corpo.put("email", email);
        corpo.put("perfis", perfis);
        if (secretariaId != null) corpo.put("secretariaId", secretariaId.toString());
        return mvc.perform(post("/api/v1/usuarios").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo)));
    }

    @Test
    @DisplayName("Admin local cria um SECRETARIO vinculado a uma secretaria; o token dele carrega a secretaria")
    void adminCriaSecretarioVinculadoASecretaria() throws Exception {
        UUID educacao = br.com.aetos.sig.fiscal.FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "SEDUC", "Educação");
        ResultActions r = criarComSecretaria(tokenAdminA, "secretaria.edu@rosario.gov.br", List.of("SECRETARIO"), educacao)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.usuario.secretariaId").value(educacao.toString()))
                .andExpect(jsonPath("$.usuario.perfis[0]").value("SECRETARIO"));
        String temporaria = senhaTemporaria(r);
        String corpo = login("rosario", "secretaria.edu@rosario.gov.br", temporaria).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String jwt = com.jayway.jsonpath.JsonPath.read(corpo, "$.accessToken");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(jwt.split("\\.")[1]));
        assertThat(payload).contains("\"secretaria_id\":\"" + educacao + "\"");
        // a listagem devolve o vinculo
        mvc.perform(get("/api/v1/usuarios").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(jsonPath("$.conteudo[?(@.email=='secretaria.edu@rosario.gov.br')].secretariaId").value(org.hamcrest.Matchers.contains(educacao.toString())));
    }

    @Test
    @DisplayName("SECRETARIO e GESTOR_CONTRATO exigem secretaria (422); secretaria de outro municipio e 404")
    void secretariaObrigatoriaParaPerfisRestritos() throws Exception {
        for (String perfil : List.of("SECRETARIO", "GESTOR_CONTRATO")) {
            criarComSecretaria(tokenAdminA, perfil.toLowerCase() + "@rosario.gov.br", List.of(perfil), null)
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.codigo").value("SECRETARIA_OBRIGATORIA"));
        }
        UUID deOutroMunicipio = br.com.aetos.sig.fiscal.FiscalTestDados.secretaria(adminJdbc(), TENANT_B, "SEDUC", "Educação");
        criarComSecretaria(tokenAdminA, "intruso@rosario.gov.br", List.of("SECRETARIO"), deOutroMunicipio)
                .andExpect(status().isNotFound());
        // quem nao e restrito nao precisa de secretaria
        criarComSecretaria(tokenAdminA, "fiscal@rosario.gov.br", List.of("FISCAL"), null).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Promover alguem a SECRETARIO exige informar a secretaria; PREFEITO tambem gere acessos; FISCAL nao")
    void promoverEPapeisDeGestao() throws Exception {
        UUID educacao = br.com.aetos.sig.fiscal.FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "SEDUC", "Educação");
        UUID id = criarUsuario(TENANT_A, "ana2@rosario.gov.br", SENHA, null, "FISCAL");
        mvc.perform(put("/api/v1/usuarios/{id}/perfis", id).header("Authorization", "Bearer " + tokenAdminA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"perfis\":[\"SECRETARIO\"]}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(put("/api/v1/usuarios/{id}/perfis", id).header("Authorization", "Bearer " + tokenAdminA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"perfis\":[\"SECRETARIO\"],\"secretariaId\":\"" + educacao + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.secretariaId").value(educacao.toString()));
        // tirar a secretaria de um SECRETARIO e recusado
        mvc.perform(put("/api/v1/usuarios/{id}/secretaria", id).header("Authorization", "Bearer " + tokenAdminA)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"secretariaId\":null}"))
                .andExpect(status().isUnprocessableEntity());

        criarUsuario(TENANT_A, "prefeito@rosario.gov.br", SENHA, null, "PREFEITO");
        criarUsuario(TENANT_A, "fiscal3@rosario.gov.br", SENHA, null, "FISCAL");
        String tokenPrefeito = token("rosario", "prefeito@rosario.gov.br", SENHA);
        String tokenFiscal = token("rosario", "fiscal3@rosario.gov.br", SENHA);
        mvc.perform(get("/api/v1/usuarios").header("Authorization", "Bearer " + tokenPrefeito)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/usuarios").header("Authorization", "Bearer " + tokenFiscal)).andExpect(status().isForbidden());
    }

    private ResultActions mudarStatus(String token, UUID id, boolean ativo) throws Exception {
        return mvc.perform(put("/api/v1/usuarios/{id}/status", id).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ativo\":" + ativo + "}"));
    }

    private ResultActions redefinir(String token, UUID id) throws Exception {
        return mvc.perform(post("/api/v1/usuarios/{id}/redefinir-senha", id).header("Authorization", "Bearer " + token));
    }

    private String senhaTemporaria(ResultActions resposta) throws Exception {
        return JsonPath.read(resposta.andReturn().getResponse().getContentAsString(), "$.senhaTemporaria");
    }

    // ---------------------------------------------------------------- criar

    @Test
    @DisplayName("Admin cria usuario: 201, senha provisoria uma vez, e ela abre a sessao com troca obrigatoria")
    void criarUsuario() throws Exception {
        ResultActions r = criar(tokenAdminA, "  João da Silva ", "Joao@Rosario.gov.br", List.of("FISCAL", "CONTROLE_INTERNO"), null)
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.usuario.email").value("joao@rosario.gov.br"))
                .andExpect(jsonPath("$.usuario.nome").value("João da Silva"))
                .andExpect(jsonPath("$.usuario.ativo").value(true))
                .andExpect(jsonPath("$.usuario.deveTrocarSenha").value(true))
                .andExpect(jsonPath("$.usuario.perfis.length()").value(2))
                .andExpect(jsonPath("$.usuario.senhaHash").doesNotExist());
        String temporaria = senhaTemporaria(r);

        assertThat(temporaria).hasSize(14);
        String hash = adminJdbc().queryForObject("SELECT senha_hash FROM usuario WHERE email = 'joao@rosario.gov.br'", String.class);
        assertThat(hash).startsWith("$2").isNotEqualTo(temporaria);   // so o hash e guardado
        login("rosario", "joao@rosario.gov.br", temporaria).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.deveTrocarSenha").value(true));
    }

    @Test
    @DisplayName("E-mail repetido no municipio: 409 (mesmo com outra caixa); em outro municipio e permitido")
    void emailDuplicado() throws Exception {
        criar(tokenAdminA, "Ana", "ana@rosario.gov.br", List.of("FISCAL"), null).andExpect(status().isCreated());

        criar(tokenAdminA, "Ana 2", "ANA@rosario.gov.br", List.of("FISCAL"), null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("CONFLITO"));

        criarUsuario(TENANT_B, "admin@saoluis.gov.br", SENHA, null, "ADMIN_LOCAL");
        String tokenB = token("saoluis", "admin@saoluis.gov.br", SENHA);
        criar(tokenB, "Ana de Sao Luis", "ana@rosario.gov.br", List.of("FISCAL"), null).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Validacao: nome vazio, e-mail invalido e sem perfis => 400 em RFC 7807 com os campos")
    void validacao() throws Exception {
        mvc.perform(post("/api/v1/usuarios").header("Authorization", "Bearer " + tokenAdminA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"\",\"email\":\"nao-e-email\",\"perfis\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", containsString("problem+json")))
                .andExpect(jsonPath("$.codigo").value("VALIDACAO"))
                .andExpect(jsonPath("$.erros.length()").value(3));
    }

    @Test
    @DisplayName("Terceirizada: exige CNPJ, e exclusiva; CNPJ so cabe nela")
    void regrasDeTerceirizada() throws Exception {
        criar(tokenAdminA, "Empresa", "rh@limpeza.com.br", List.of("TERCEIRIZADA"), null)
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("CNPJ_OBRIGATORIO"));
        criar(tokenAdminA, "Empresa", "rh@limpeza.com.br", List.of("TERCEIRIZADA", "FISCAL"), "11222333000181")
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("TERCEIRIZADA_EXCLUSIVO"));
        criar(tokenAdminA, "Fiscal", "fiscal@rosario.gov.br", List.of("FISCAL"), "11222333000181")
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("CNPJ_SOMENTE_TERCEIRIZADA"));
        criar(tokenAdminA, "Empresa", "rh@limpeza.com.br", List.of("TERCEIRIZADA"), "11222333000181")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.usuario.fornecedorCnpj").value("11222333000181"));
    }

    @Test
    @DisplayName("MASTER so e concedido por MASTER: o ADMIN_LOCAL recebe 403 e nem ve o perfil na lista")
    void concederMaster() throws Exception {
        adminJdbc().update("INSERT INTO perfil (tenant_id, codigo, nome) VALUES (?, 'MASTER', 'Administrador master')", TENANT_A);
        criarUsuario(TENANT_A, "master@rosario.gov.br", SENHA, null, "MASTER");
        String tokenMaster = token("rosario", "master@rosario.gov.br", SENHA);

        criar(tokenAdminA, "Quer ser master", "x@rosario.gov.br", List.of("MASTER"), null).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/usuarios/perfis").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.codigo=='MASTER')]").isEmpty())
                .andExpect(jsonPath("$[?(@.codigo=='ADMIN_LOCAL')]").isNotEmpty());

        mvc.perform(get("/api/v1/usuarios/perfis").header("Authorization", "Bearer " + tokenMaster))
                .andExpect(jsonPath("$[?(@.codigo=='MASTER')]").isNotEmpty());
        criar(tokenMaster, "Novo master", "novo.master@rosario.gov.br", List.of("MASTER"), null).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Permissao: sem token 401; fiscal 403 em tudo; so ADMIN_LOCAL e MASTER gerenciam")
    void permissao() throws Exception {
        criarUsuario(TENANT_A, "fiscal@rosario.gov.br", SENHA, null, "FISCAL");
        String tokenFiscal = token("rosario", "fiscal@rosario.gov.br", SENHA);

        mvc.perform(get("/api/v1/usuarios")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/usuarios").header("Authorization", "Bearer " + tokenFiscal)).andExpect(status().isForbidden());
        criar(tokenFiscal, "X", "x@rosario.gov.br", List.of("FISCAL"), null).andExpect(status().isForbidden());
        mudarStatus(tokenFiscal, adminA, false).andExpect(status().isForbidden());
        redefinir(tokenFiscal, adminA).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- listar

    @Test
    @DisplayName("Listagem: pagina, ordena por nome, busca (inclusive curingas literais) e filtra por status")
    void listagem() throws Exception {
        for (int i = 1; i <= 12; i++) {
            criarUsuario(TENANT_A, String.format("fiscal%02d@rosario.gov.br", i), SENHA, null, "FISCAL");
        }
        adminJdbc().update("UPDATE usuario SET nome = 'Zeca 100% Fiscal' WHERE email = 'fiscal01@rosario.gov.br'");
        adminJdbc().update("UPDATE usuario SET ativo = false WHERE email = 'fiscal02@rosario.gov.br'");

        mvc.perform(get("/api/v1/usuarios").param("tamanho", "5").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(13))          // 12 + o admin
                .andExpect(jsonPath("$.totalPaginas").value(3))
                .andExpect(jsonPath("$.conteudo.length()").value(5))
                .andExpect(jsonPath("$.conteudo[0].senhaHash").doesNotExist());
        mvc.perform(get("/api/v1/usuarios").param("busca", "FISCAL07").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/usuarios").param("busca", "100%").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(jsonPath("$.total").value(1));          // "%" nao vira curinga
        mvc.perform(get("/api/v1/usuarios").param("busca", "%").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(jsonPath("$.total").value(1));
        mvc.perform(get("/api/v1/usuarios").param("ativo", "false").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.conteudo[0].email").value("fiscal02@rosario.gov.br"));
    }

    @Test
    @DisplayName("Listagem e isolada: o admin de um municipio nunca ve usuarios do outro")
    void listagemIsolada() throws Exception {
        criarUsuario(TENANT_B, "admin@saoluis.gov.br", SENHA, null, "ADMIN_LOCAL");
        criarUsuario(TENANT_B, "secreto@saoluis.gov.br", SENHA, null, "PREFEITO");

        mvc.perform(get("/api/v1/usuarios").header("Authorization", "Bearer " + tokenAdminA))
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.conteudo[0].email").value("admin@rosario.gov.br"));
    }

    // ---------------------------------------------------------------- status

    @Test
    @DisplayName("Inativar tira o acesso (login 401); reativar devolve")
    void ativarEInativar() throws Exception {
        UUID id = criarUsuario(TENANT_A, "ana@rosario.gov.br", SENHA, null, "FISCAL");

        mudarStatus(tokenAdminA, id, false).andExpect(status().isOk()).andExpect(jsonPath("$.ativo").value(false));
        login("rosario", "ana@rosario.gov.br", SENHA).andExpect(status().isUnauthorized());

        mudarStatus(tokenAdminA, id, true).andExpect(status().isOk()).andExpect(jsonPath("$.ativo").value(true));
        login("rosario", "ana@rosario.gov.br", SENHA).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Ninguem inativa a si mesmo (422); conta de outro municipio e 404")
    void limitesDoStatus() throws Exception {
        UUID doOutroMunicipio = criarUsuario(TENANT_B, "alheio@saoluis.gov.br", SENHA, null, "FISCAL");

        mudarStatus(tokenAdminA, adminA, false).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("NAO_PODE_INATIVAR_A_SI_MESMO"));
        mudarStatus(tokenAdminA, doOutroMunicipio, false).andExpect(status().isNotFound());
        mudarStatus(tokenAdminA, UUID.randomUUID(), false).andExpect(status().isNotFound());
        assertThat(adminJdbc().queryForObject("SELECT ativo FROM usuario WHERE id = ?", Boolean.class, doOutroMunicipio)).isTrue();
    }

    @Test
    @DisplayName("ADMIN_LOCAL nao mexe em conta MASTER (403)")
    void adminNaoGereMaster() throws Exception {
        adminJdbc().update("INSERT INTO perfil (tenant_id, codigo, nome) VALUES (?, 'MASTER', 'Administrador master')", TENANT_A);
        UUID master = criarUsuario(TENANT_A, "master@rosario.gov.br", SENHA, null, "MASTER");

        mudarStatus(tokenAdminA, master, false).andExpect(status().isForbidden());
        redefinir(tokenAdminA, master).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- redefinir senha

    @Test
    @DisplayName("Redefinir: gera senha provisoria nova, a antiga morre, o bloqueio e liberado")
    void redefinirSenha() throws Exception {
        UUID id = criarUsuario(TENANT_A, "ana@rosario.gov.br", SENHA, null, "FISCAL");
        for (int i = 0; i < Usuario.MAX_FALHAS; i++) login("rosario", "ana@rosario.gov.br", "errada-" + i);
        login("rosario", "ana@rosario.gov.br", SENHA).andExpect(status().isTooManyRequests());   // bloqueada

        ResultActions r = redefinir(tokenAdminA, id).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")));
        String nova = senhaTemporaria(r);

        login("rosario", "ana@rosario.gov.br", SENHA).andExpect(status().isUnauthorized());
        login("rosario", "ana@rosario.gov.br", nova).andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.deveTrocarSenha").value(true));
    }

    @Test
    @DisplayName("Redefinir a propria senha: 422; conta de outro municipio: 404")
    void limitesDaRedefinicao() throws Exception {
        UUID alheio = criarUsuario(TENANT_B, "alheio@saoluis.gov.br", SENHA, null, "FISCAL");

        redefinir(tokenAdminA, adminA).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("USE_A_TROCA_DE_SENHA"));
        redefinir(tokenAdminA, alheio).andExpect(status().isNotFound());
        login("saoluis", "alheio@saoluis.gov.br", SENHA).andExpect(status().isOk());   // senha dele intacta
    }

    // ---------------------------------------------------------------- troca da propria senha

    @Test
    @DisplayName("Troca da propria senha: senha atual errada e 422 (nunca 401); fraca e 422; valida encerra a obrigacao")
    void trocaDaPropriaSenha() throws Exception {
        String temporaria = senhaTemporaria(criar(tokenAdminA, "Ana", "ana@rosario.gov.br", List.of("FISCAL"), null));
        String tokenAna = token("rosario", "ana@rosario.gov.br", temporaria);

        trocar(tokenAna, "errada-123", "Nova-senha-456").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("SENHA_ATUAL_INCORRETA"));
        trocar(tokenAna, temporaria, "curta").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("SENHA_FRACA"));
        trocar(tokenAna, temporaria, temporaria).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("SENHA_REPETIDA"));

        trocar(tokenAna, temporaria, "Nova-senha-456").andExpect(status().isNoContent());

        login("rosario", "ana@rosario.gov.br", temporaria).andExpect(status().isUnauthorized());
        login("rosario", "ana@rosario.gov.br", "Nova-senha-456").andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario.deveTrocarSenha").value(false));
    }

    // ---------------------------------------------------------------- editar perfis

    private ResultActions alterarPerfis(String token, UUID id, List<String> perfis, String cnpj) throws Exception {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("perfis", perfis);
        if (cnpj != null) corpo.put("fornecedorCnpj", cnpj);
        return mvc.perform(put("/api/v1/usuarios/{id}/perfis", id).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo)));
    }

    private List<String> perfisNoBanco(UUID id) {
        return adminJdbc().queryForList("""
                SELECT p.codigo FROM usuario_perfil up JOIN perfil p ON p.tenant_id = up.tenant_id AND p.id = up.perfil_id
                 WHERE up.usuario_id = ? ORDER BY p.codigo""", String.class, id);
    }

    @Test
    @DisplayName("Editar perfis substitui os vinculos (remove o que saiu, acrescenta o que entrou) e devolve a conta atualizada")
    void editarPerfis() throws Exception {
        UUID id = criarUsuario(TENANT_A, "ana@rosario.gov.br", SENHA, null, "FISCAL", "SECRETARIO");

        alterarPerfis(tokenAdminA, id, List.of("FISCAL", "PREFEITO"), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.perfis.length()").value(2))
                .andExpect(jsonPath("$.perfis[?(@=='PREFEITO')]").isNotEmpty())
                .andExpect(jsonPath("$.perfis[?(@=='SECRETARIO')]").isEmpty());

        assertThat(perfisNoBanco(id)).containsExactly("FISCAL", "PREFEITO");
        // idempotente: repetir a mesma lista nao muda nada nem falha
        alterarPerfis(tokenAdminA, id, List.of("PREFEITO", "FISCAL"), null).andExpect(status().isOk());
        assertThat(perfisNoBanco(id)).containsExactly("FISCAL", "PREFEITO");
    }

    @Test
    @DisplayName("Editar perfis: lista vazia ou perfil inexistente e 400; sem papel adequado e 403")
    void editarPerfisValidacaoEPermissao() throws Exception {
        UUID id = criarUsuario(TENANT_A, "ana@rosario.gov.br", SENHA, null, "FISCAL");
        criarUsuario(TENANT_A, "fiscal@rosario.gov.br", SENHA, null, "FISCAL");
        String tokenFiscal = token("rosario", "fiscal@rosario.gov.br", SENHA);

        alterarPerfis(tokenAdminA, id, List.of(), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("VALIDACAO"));
        alterarPerfis(tokenAdminA, id, List.of("DEUS"), null).andExpect(status().isBadRequest());
        alterarPerfis(tokenFiscal, id, List.of("PREFEITO"), null).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/usuarios/{id}/perfis", id).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        assertThat(perfisNoBanco(id)).containsExactly("FISCAL");
    }

    @Test
    @DisplayName("Editar perfis de conta de OUTRO municipio: 404, e nada e alterado")
    void editarPerfisDeOutroMunicipio() throws Exception {
        UUID alheio = criarUsuario(TENANT_B, "alheio@saoluis.gov.br", SENHA, null, "FISCAL");

        alterarPerfis(tokenAdminA, alheio, List.of("PREFEITO"), null).andExpect(status().isNotFound());

        assertThat(perfisNoBanco(alheio)).containsExactly("FISCAL");
    }

    @Test
    @DisplayName("MASTER: so MASTER concede e so MASTER altera conta MASTER")
    void editarPerfisEMaster() throws Exception {
        adminJdbc().update("INSERT INTO perfil (tenant_id, codigo, nome) VALUES (?, 'MASTER', 'Administrador master')", TENANT_A);
        UUID comum = criarUsuario(TENANT_A, "ana@rosario.gov.br", SENHA, null, "FISCAL");
        UUID master = criarUsuario(TENANT_A, "master@rosario.gov.br", SENHA, null, "MASTER", "PREFEITO");
        String tokenMaster = token("rosario", "master@rosario.gov.br", SENHA);

        alterarPerfis(tokenAdminA, comum, List.of("FISCAL", "MASTER"), null).andExpect(status().isForbidden());
        alterarPerfis(tokenAdminA, master, List.of("PREFEITO"), null).andExpect(status().isForbidden());   // nem rebaixar
        assertThat(perfisNoBanco(comum)).containsExactly("FISCAL");
        assertThat(perfisNoBanco(master)).containsExactly("MASTER", "PREFEITO");

        alterarPerfis(tokenMaster, comum, List.of("FISCAL", "MASTER"), null).andExpect(status().isOk());
        alterarPerfis(tokenMaster, master, List.of("MASTER"), null).andExpect(status().isOk());
        assertThat(perfisNoBanco(comum)).containsExactly("FISCAL", "MASTER");
    }

    @Test
    @DisplayName("Quem administra nao tira de si mesmo o acesso administrativo (422), mas pode mudar os demais perfis")
    void autoEdicao() throws Exception {
        alterarPerfis(tokenAdminA, adminA, List.of("PREFEITO"), null).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("NAO_PODE_REMOVER_O_PROPRIO_ACESSO_ADMINISTRATIVO"));
        alterarPerfis(tokenAdminA, adminA, List.of("ADMIN_LOCAL", "PREFEITO"), null).andExpect(status().isOk());
        assertThat(perfisNoBanco(adminA)).containsExactly("ADMIN_LOCAL", "PREFEITO");
    }

    @Test
    @DisplayName("Terceirizada na edicao: exige CNPJ e e exclusiva; ao sair do perfil o CNPJ e removido")
    void editarParaTerceirizada() throws Exception {
        UUID id = criarUsuario(TENANT_A, "ana@rosario.gov.br", SENHA, null, "FISCAL");

        alterarPerfis(tokenAdminA, id, List.of("TERCEIRIZADA"), null).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("CNPJ_OBRIGATORIO"));
        alterarPerfis(tokenAdminA, id, List.of("TERCEIRIZADA", "FISCAL"), "11222333000181").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("TERCEIRIZADA_EXCLUSIVO"));
        alterarPerfis(tokenAdminA, id, List.of("TERCEIRIZADA"), "11222333000181").andExpect(status().isOk())
                .andExpect(jsonPath("$.fornecedorCnpj").value("11222333000181"));
        alterarPerfis(tokenAdminA, id, List.of("FISCAL"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.fornecedorCnpj").doesNotExist());
    }

    /**
     * Documenta a LIMITACAO do JWT stateless (veja o comentario em UsuarioController.alterarPerfis): o token
     * ja emitido segue com os papeis antigos; so o proximo login traz os novos. Se este teste falhar porque a
     * revogacao imediata (blacklist com Redis) foi implementada, ele deve ser invertido.
     */
    @Test
    @DisplayName("LIMITACAO conhecida: o token antigo mantem os papeis ate expirar; um novo login traz os atuais")
    void tokenAntigoNaoReflete() throws Exception {
        UUID id = criarUsuario(TENANT_A, "ana@rosario.gov.br", SENHA, null, "FISCAL");
        String tokenAntigo = token("rosario", "ana@rosario.gov.br", SENHA);
        String rotaDoPrefeito = "/api/v1/executivo/lrf";
        mvc.perform(get(rotaDoPrefeito).header("Authorization", "Bearer " + tokenAntigo)).andExpect(status().isForbidden());

        alterarPerfis(tokenAdminA, id, List.of("PREFEITO"), null).andExpect(status().isOk());

        // token antigo: ainda FISCAL => segue sem acesso ao painel do prefeito
        mvc.perform(get(rotaDoPrefeito).header("Authorization", "Bearer " + tokenAntigo)).andExpect(status().isForbidden());
        // token novo: PREFEITO => autorizado (404 = sem apuracao cadastrada, mas passou da autorizacao)
        String tokenNovo = token("rosario", "ana@rosario.gov.br", SENHA);
        mvc.perform(get(rotaDoPrefeito).header("Authorization", "Bearer " + tokenNovo)).andExpect(status().isNotFound());
    }

    private ResultActions trocar(String token, String atual, String nova) throws Exception {
        return mvc.perform(put("/api/v1/usuarios/me/senha").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("senhaAtual", atual, "novaSenha", nova))));
    }
}
