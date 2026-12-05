package br.com.aetos.sig.auth;

import br.com.aetos.sig.IntegrationTestBase;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Login e sessao de ponta a ponta com o PostgreSQL real e o decoder REAL (sem o jwt() simulado):
 * o token emitido pelo login e o que protege as demais rotas.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class AuthApiIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "Senha-forte-123";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JwtEncoder encoder;

    @Autowired
    private JwtProperties jwtProps;

    private ResultActions login(String dominio, String email, String senha) throws Exception {
        Map<String, Object> corpo = new java.util.LinkedHashMap<>();
        if (dominio != null) corpo.put("dominio", dominio);
        corpo.put("email", email);
        corpo.put("senha", senha);
        return mvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo)));
    }

    private String token(String dominio, String email, String senha) throws Exception {
        String corpo = login(dominio, email, senha).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(corpo, "$.accessToken");
    }

    // ---------------------------------------------------------------- login

    @Test
    @DisplayName("Login valido devolve o JWT e o resumo do usuario com seus perfis")
    void loginValido() throws Exception {
        criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");

        login("rosario", "maria@rosario.gov.br", SENHA)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.usuario.email").value("maria@rosario.gov.br"))
                .andExpect(jsonPath("$.usuario.tenantId").value(TENANT_A.toString()))
                .andExpect(jsonPath("$.usuario.perfis[0]").value("PREFEITO"))
                .andExpect(jsonPath("$.usuario.senhaHash").doesNotExist());
    }

    @Test
    @DisplayName("E-mail sem diferenciar maiusculas")
    void emailNaoDiferenciaCaixa() throws Exception {
        criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");

        login("rosario", "  MARIA@Rosario.GOV.br", SENHA).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Senha errada, e-mail inexistente e municipio desconhecido: o MESMO 401")
    void recusasSaoIndistinguiveis() throws Exception {
        criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");

        String senhaErrada = login("rosario", "maria@rosario.gov.br", "outra-senha")
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String emailInexistente = login("rosario", "ninguem@rosario.gov.br", SENHA)
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String municipioInexistente = login("naoexiste", "maria@rosario.gov.br", SENHA)
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();

        for (String corpo : List.of(senhaErrada, emailInexistente, municipioInexistente)) {
            assertThat((String) JsonPath.read(corpo, "$.codigo")).isEqualTo("CREDENCIAIS_INVALIDAS");
            assertThat((String) JsonPath.read(corpo, "$.detail")).isEqualTo("E-mail ou senha invalidos");
        }
    }

    @Test
    @DisplayName("O mesmo e-mail em dois municipios: cada senha vale so no seu municipio")
    void isolamentoDeUsuariosEntreMunicipios() throws Exception {
        criarUsuario(TENANT_A, "joao@prefeitura.gov.br", "senha-de-rosario-1", null, "FISCAL");
        criarUsuario(TENANT_B, "joao@prefeitura.gov.br", "senha-de-sao-luis-2", null, "PREFEITO");

        login("rosario", "joao@prefeitura.gov.br", "senha-de-sao-luis-2").andExpect(status().isUnauthorized());
        login("saoluis", "joao@prefeitura.gov.br", "senha-de-rosario-1").andExpect(status().isUnauthorized());

        String doA = token("rosario", "joao@prefeitura.gov.br", "senha-de-rosario-1");
        assertThat(claim(doA, "tenant_id")).isEqualTo(TENANT_A.toString());
        String doB = token("saoluis", "joao@prefeitura.gov.br", "senha-de-sao-luis-2");
        assertThat(claim(doB, "tenant_id")).isEqualTo(TENANT_B.toString());
    }

    @Test
    @DisplayName("Usuario inativo nao entra, mesmo com a senha certa")
    void usuarioInativoNaoEntra() throws Exception {
        UUID id = criarUsuario(TENANT_A, "inativo@rosario.gov.br", SENHA, null, "PREFEITO");
        adminJdbc().update("UPDATE usuario SET ativo = false WHERE id = ?", id);

        login("rosario", "inativo@rosario.gov.br", SENHA).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("5 senhas erradas bloqueiam a conta: a 6a tentativa, ate com a senha certa, recebe 429")
    void bloqueioPorTentativas() throws Exception {
        criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");

        for (int i = 0; i < Usuario.MAX_FALHAS; i++) {
            login("rosario", "maria@rosario.gov.br", "errada-" + i).andExpect(status().isUnauthorized());
        }

        login("rosario", "maria@rosario.gov.br", SENHA)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.codigo").value("CONTA_BLOQUEADA"));
    }

    @Test
    @DisplayName("Login bem-sucedido zera as falhas anteriores")
    void sucessoZeraFalhas() throws Exception {
        criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");

        for (int i = 0; i < Usuario.MAX_FALHAS - 1; i++) {
            login("rosario", "maria@rosario.gov.br", "errada-" + i).andExpect(status().isUnauthorized());
        }
        login("rosario", "maria@rosario.gov.br", SENHA).andExpect(status().isOk());
        // sem o zeramento, esta unica falha seria a 5a e bloquearia a conta
        login("rosario", "maria@rosario.gov.br", "errada").andExpect(status().isUnauthorized());
        login("rosario", "maria@rosario.gov.br", SENHA).andExpect(status().isOk());
    }

    @Test
    @DisplayName("Corpo invalido: 400 com a lista de campos")
    void validacaoDoCorpo() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nao-e-email\",\"senha\":\"\",\"dominio\":\"Ros ario!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value("VALIDACAO"))
                .andExpect(jsonPath("$.erros.length()").value(3));
    }

    // ---------------------------------------------------------------- sessao

    @Test
    @DisplayName("O token do login abre as rotas protegidas e /usuarios/me traz o usuario certo")
    void tokenDoLoginAbreAsRotasProtegidas() throws Exception {
        criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");
        String token = token("rosario", "maria@rosario.gov.br", SENHA);

        mvc.perform(get("/api/v1/usuarios/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("maria@rosario.gov.br"))
                .andExpect(jsonPath("$.perfis[0]").value("PREFEITO"));
        // o papel PREFEITO libera a leitura de contratos; o RLS devolve so o do municipio dele
        mvc.perform(get("/api/v1/contratos").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test
    @DisplayName("O papel do token manda: FISCAL nao cria contrato (403)")
    void papelDoTokenEAplicado() throws Exception {
        criarUsuario(TENANT_A, "joao@rosario.gov.br", SENHA, null, "FISCAL");
        String token = token("rosario", "joao@rosario.gov.br", SENHA);

        // corpo VALIDO de proposito: o @Valid roda antes do @PreAuthorize, entao um corpo vazio daria 400
        // e nao exercitaria a checagem de papel do token
        String aditivoValido = """
                {"tipo": "ACRESCIMO", "valorVariacao": "1000.00", "justificativa": "Ampliacao do escopo"}
                """;
        mvc.perform(post("/api/v1/contratos/{id}/aditivos", java.util.UUID.randomUUID())
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(aditivoValido))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Sem token, token adulterado ou expirado: 401")
    void tokensInvalidosRetornam401() throws Exception {
        criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");
        String token = token("rosario", "maria@rosario.gov.br", SENHA);
        String adulterado = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");

        mvc.perform(get("/api/v1/usuarios/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/usuarios/me").header("Authorization", "Bearer " + adulterado))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/usuarios/me").header("Authorization", "Bearer " + tokenExpirado()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Usuario desativado depois do login perde o acesso em /usuarios/me")
    void desativadoDepoisDoLogin() throws Exception {
        UUID id = criarUsuario(TENANT_A, "maria@rosario.gov.br", SENHA, null, "PREFEITO");
        String token = token("rosario", "maria@rosario.gov.br", SENHA);
        adminJdbc().update("UPDATE usuario SET ativo = false WHERE id = ?", id);

        mvc.perform(get("/api/v1/usuarios/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value("SESSAO_INVALIDA"));
    }

    @Test
    @DisplayName("Cada municipio nasce com os 8 perfis comuns (MASTER e so do municipio raiz)")
    void perfisProvisionadosPorMunicipio() {
        Integer a = adminJdbc().queryForObject("SELECT count(*) FROM perfil WHERE tenant_id = ?", Integer.class, TENANT_A);
        Integer b = adminJdbc().queryForObject("SELECT count(*) FROM perfil WHERE tenant_id = ?", Integer.class, TENANT_B);
        Integer master = adminJdbc().queryForObject(
                "SELECT count(*) FROM perfil WHERE codigo = 'MASTER' AND tenant_id IN (?, ?)", Integer.class, TENANT_A, TENANT_B);

        assertThat(a).isEqualTo(Papel.values().length - 1);
        assertThat(b).isEqualTo(Papel.values().length - 1);
        assertThat(master).isZero();
    }

    // ---------------------------------------------------------------- utilitarios

    private String tokenExpirado() {
        Instant agora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwtProps.emissor())
                .subject(UUID.randomUUID().toString())
                .issuedAt(agora.minus(Duration.ofHours(10)))
                .expiresAt(agora.minus(Duration.ofHours(2))) // alem da tolerancia de relogio do decoder
                .claim("tenant_id", TENANT_A.toString())
                .claim("roles", List.of("PREFEITO"))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private String claim(String token, String nome) throws Exception {
        String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        return JsonPath.read(payload, "$." + nome);
    }
}
