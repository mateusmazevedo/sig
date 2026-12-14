package br.com.aetos.sig.folha;

import br.com.aetos.sig.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Folha por servidor: carga, consulta, papel restrito, CPF mascarado, isolamento por municipio e auditoria. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class FolhaServidorIntegrationTest extends IntegrationTestBase {

    private static final String CABECALHO = "matricula;nome;cpf;secretaria;vinculo;cargo;tipo;codigo;descricao;valor\n";
    private static final String COMPETENCIA = "2026-10";

    /** Duas pessoas, cinco rubricas: Ana (salario + gratificacao - INSS - IR + encargo patronal) e Bruno (so salario). */
    private static final String PLANILHA_OK = CABECALHO
            + "1001;Ana Souza;123.456.789-09;Educação;Efetivo;Professora;PROVENTO;001;Vencimento base;3.000,00\n"
            + "1001;Ana Souza;123.456.789-09;Educação;Efetivo;Professora;GRATIFICACAO;G10;Regência de classe;500,00\n"
            + "1001;Ana Souza;123.456.789-09;Educação;Efetivo;Professora;DESCONTO;D01;INSS;330,00\n"
            + "1001;Ana Souza;123.456.789-09;Educação;Efetivo;Professora;DESCONTO;D02;Imposto de renda;250,00\n"
            + "1001;Ana Souza;123.456.789-09;Educação;Efetivo;Professora;ENCARGO;E01;Patronal INSS;600,00\n"
            + "1002;Bruno Lima;987.654.321-00;Saúde;Comissionado;Motorista;PROVENTO;001;Vencimento base;2.000,00\n";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate app;      // sig_app: o que a aplicacao enxerga (com RLS)

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("email", "controle@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private static MockMultipartFile planilha(String conteudo) {
        return new MockMultipartFile("arquivo", "folha.csv", "text/csv", conteudo.getBytes(StandardCharsets.UTF_8));
    }

    private org.springframework.test.web.servlet.ResultActions carregar(UUID tenant, String papel, String conteudo, String comp) throws Exception {
        return mvc.perform(multipart("/api/v1/folha/servidores/carga").file(planilha(conteudo)).param("competencia", comp)
                .with(token(tenant, papel)));
    }

    private String idDeAna(UUID tenant) {
        return comoTenant(tenant, () -> app.queryForObject("SELECT id::text FROM folha_servidor WHERE matricula = '1001'", String.class));
    }

    // ------------------------------------------------------------------ unitarios (parsers)

    @Test
    @DisplayName("valor em formato brasileiro e americano; negativo e invalido recusados")
    void valores() {
        assertThat(FolhaServidorService.dinheiro("1.234,56")).isEqualTo(new BigDecimal("1234.56"));
        assertThat(FolhaServidorService.dinheiro("1234.5")).isEqualTo(new BigDecimal("1234.50"));
        assertThat(FolhaServidorService.dinheiro("R$ 500,00")).isEqualTo(new BigDecimal("500.00"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> FolhaServidorService.dinheiro("-10,00")).hasMessageContaining("Valor inválido");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> FolhaServidorService.dinheiro("abc")).hasMessageContaining("Valor inválido");
    }

    @Test
    @DisplayName("CPF: so o mascarado sai; CPF curto ou repetido e recusado")
    void cpfMascarado() {
        assertThat(CpfMascara.mascarar("123.456.789-09")).isEqualTo("***.456.789-**");
        assertThat(CpfMascara.mascarar("12345678909")).isEqualTo("***.456.789-**");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> CpfMascara.mascarar("1234")).hasMessageContaining("11 dígitos");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> CpfMascara.mascarar("111.111.111-11")).hasMessageContaining("11 dígitos");
    }

    @Test
    @DisplayName("tipos de rubrica: sinonimos aceitos, desconhecido recusado")
    void tipos() {
        assertThat(FolhaServidorService.tipoDe("Vencimento")).isEqualTo("PROVENTO");
        assertThat(FolhaServidorService.tipoDe("Descontos")).isEqualTo("DEDUCAO");
        assertThat(FolhaServidorService.tipoDe("encargo patronal")).isEqualTo("ENCARGO");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> FolhaServidorService.tipoDe("bonus")).hasMessageContaining("Tipo de rubrica");
    }

    // ------------------------------------------------------------------ carga

    @Test
    @DisplayName("carga: totais vem das rubricas (bruto, deducoes, encargos, liquido) e o CPF grava so mascarado")
    void cargaCalculaTotais() throws Exception {
        carregar(TENANT_A, "CONTROLE_INTERNO", PLANILHA_OK, COMPETENCIA).andExpect(status().isCreated())
                .andExpect(jsonPath("$.servidores").value(2)).andExpect(jsonPath("$.rubricas").value(6));

        Map<String, Object> ana = comoTenant(TENANT_A, () -> app.queryForMap(
                "SELECT bruto, deducoes, encargos_patronais, liquido, cpf_mascarado FROM folha_servidor WHERE matricula = '1001'"));
        assertThat(ana.get("bruto")).isEqualTo(new BigDecimal("3500.00"));       // 3000 + 500
        assertThat(ana.get("deducoes")).isEqualTo(new BigDecimal("580.00"));     // 330 + 250
        assertThat(ana.get("encargos_patronais")).isEqualTo(new BigDecimal("600.00"));
        assertThat(ana.get("liquido")).isEqualTo(new BigDecimal("2920.00"));
        assertThat(ana.get("cpf_mascarado")).isEqualTo("***.456.789-**");

        // o CPF completo nao esta em nenhuma coluna do banco
        Integer achados = comoTenant(TENANT_A, () -> app.queryForObject(
                "SELECT count(*) FROM folha_servidor f WHERE f.cpf_mascarado LIKE '%12345678909%' OR f.cpf_mascarado LIKE '%123.456.789-09%'", Integer.class));
        assertThat(achados).isZero();
    }

    @Test
    @DisplayName("carga com linha invalida: TUDO OU NADA (422 com as linhas), nada gravado")
    void cargaTudoOuNada() throws Exception {
        String ruim = PLANILHA_OK + "1003;Carla;111.222.333-44;Saúde;Efetivo;Enfermeira;BONUS;001;Algo;100,00\n"
                + "1004;;999.888.777-66;Saúde;Efetivo;Agente;PROVENTO;001;Vencimento;1.000,00\n";
        carregar(TENANT_A, "PREFEITO", ruim, COMPETENCIA).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("CARGA_RECUSADA"))
                .andExpect(jsonPath("$.detalhes.totalErros").value(2));
        Integer n = comoTenant(TENANT_A, () -> app.queryForObject("SELECT count(*) FROM folha_servidor", Integer.class));
        assertThat(n).isZero();
    }

    @Test
    @DisplayName("mesma matricula com nome diferente na planilha e recusada")
    void servidorInconsistente() throws Exception {
        String ruim = CABECALHO
                + "1001;Ana Souza;123.456.789-09;Educação;Efetivo;Professora;PROVENTO;001;Vencimento;3.000,00\n"
                + "1001;Ana Maria;123.456.789-09;Educação;Efetivo;Professora;DESCONTO;D01;INSS;330,00\n";
        carregar(TENANT_A, "PREFEITO", ruim, COMPETENCIA).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detalhes.erros[0].codigo").value("SERVIDOR_INCONSISTENTE"));
    }

    @Test
    @DisplayName("recarga da mesma competencia substitui tudo (sem duplicar servidores nem rubricas)")
    void recargaSubstitui() throws Exception {
        carregar(TENANT_A, "PREFEITO", PLANILHA_OK, COMPETENCIA).andExpect(status().isCreated());
        carregar(TENANT_A, "PREFEITO", PLANILHA_OK, COMPETENCIA).andExpect(status().isCreated());
        Integer servidores = comoTenant(TENANT_A, () -> app.queryForObject("SELECT count(*) FROM folha_servidor", Integer.class));
        Integer rubricas = comoTenant(TENANT_A, () -> app.queryForObject("SELECT count(*) FROM folha_servidor_rubrica", Integer.class));
        assertThat(servidores).isEqualTo(2);
        assertThat(rubricas).isEqualTo(6);
    }

    @Test
    @DisplayName("competencia futura e recusada")
    void competenciaFutura() throws Exception {
        carregar(TENANT_A, "PREFEITO", PLANILHA_OK, "2999-01").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.codigo").value("COMPETENCIA_FUTURA"));
    }

    // ------------------------------------------------------------------ consulta e papeis

    @Test
    @DisplayName("lista (sem rubricas, CPF mascarado) e detalhe (com rubricas); filtro por secretaria")
    void listaEDetalhe() throws Exception {
        carregar(TENANT_A, "PREFEITO", PLANILHA_OK, COMPETENCIA).andExpect(status().isCreated());

        mvc.perform(get("/api/v1/folha/servidores").param("competencia", COMPETENCIA).with(token(TENANT_A, "CONTROLE_INTERNO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.conteudo", hasSize(2)))
                .andExpect(jsonPath("$.conteudo[0].cpfMascarado").value("***.456.789-**"))
                .andExpect(jsonPath("$.conteudo[0].rubricas").doesNotExist());

        mvc.perform(get("/api/v1/folha/servidores").param("competencia", COMPETENCIA).param("secretaria", "Saúde")
                        .with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.conteudo[0].nome").value("Bruno Lima"));

        String id = idDeAna(TENANT_A);
        mvc.perform(get("/api/v1/folha/servidores/{id}", id).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.liquido").value(2920.00))
                .andExpect(jsonPath("$.rubricas", hasSize(5)))
                .andExpect(jsonPath("$.rubricas[?(@.tipo=='ENCARGO')].valor").value(org.hamcrest.Matchers.contains(600.00)));

        mvc.perform(get("/api/v1/folha/servidores/competencias").with(token(TENANT_A, "CONTROLE_INTERNO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0]").value(COMPETENCIA));
    }

    @Test
    @DisplayName("papel restrito: gestor, fiscal e financeiro nao leem nem carregam (403); sem login, 401")
    void papelRestrito() throws Exception {
        carregar(TENANT_A, "PREFEITO", PLANILHA_OK, COMPETENCIA).andExpect(status().isCreated());
        String id = idDeAna(TENANT_A);
        for (String papel : List.of("FISCAL", "FINANCEIRO", "SECRETARIO", "GESTOR_CONTRATO")) {
            mvc.perform(get("/api/v1/folha/servidores").param("competencia", COMPETENCIA).with(token(TENANT_A, papel))).andExpect(status().isForbidden());
            mvc.perform(get("/api/v1/folha/servidores/{id}", id).with(token(TENANT_A, papel))).andExpect(status().isForbidden());
            carregar(TENANT_A, papel, PLANILHA_OK, COMPETENCIA).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/folha/servidores").param("competencia", COMPETENCIA)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("ISOLAMENTO: o municipio B nao lista, nao abre o detalhe e nao ve a competencia do A")
    void isolamento() throws Exception {
        carregar(TENANT_A, "PREFEITO", PLANILHA_OK, COMPETENCIA).andExpect(status().isCreated());
        String id = idDeAna(TENANT_A);

        mvc.perform(get("/api/v1/folha/servidores/{id}", id).with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/folha/servidores").param("competencia", COMPETENCIA).with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/folha/servidores/competencias").with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));

        // a carga do B nao mexe na do A
        carregar(TENANT_B, "PREFEITO", PLANILHA_OK.replace("1001", "2001").replace("1002", "2002"), COMPETENCIA).andExpect(status().isCreated());
        Integer doA = comoTenant(TENANT_A, () -> app.queryForObject("SELECT count(*) FROM folha_servidor WHERE matricula = '1001'", Integer.class));
        assertThat(doA).isEqualTo(1);
    }

    @Test
    @DisplayName("auditoria: carga, consulta e consulta individual entram na trilha, com quem e o que")
    void auditoriaDaFolha() throws Exception {
        carregar(TENANT_A, "CONTROLE_INTERNO", PLANILHA_OK, COMPETENCIA).andExpect(status().isCreated());
        mvc.perform(get("/api/v1/folha/servidores").param("competencia", COMPETENCIA).with(token(TENANT_A, "CONTROLE_INTERNO"))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/folha/servidores/{id}", idDeAna(TENANT_A)).with(token(TENANT_A, "CONTROLE_INTERNO"))).andExpect(status().isOk());

        var acoes = adminJdbc().queryForList("SELECT acao, detalhe FROM auditoria_log WHERE tenant_id = ? ORDER BY data_hora, id", TENANT_A);
        var nomes = acoes.stream().map(m -> (String) m.get("acao")).toList();
        assertThat(nomes).containsSubsequence("FOLHA_SERVIDOR_CARGA", "FOLHA_SERVIDOR_CONSULTA", "FOLHA_SERVIDOR_CONSULTA_INDIVIDUAL");
        assertThat((String) acoes.get(0).get("detalhe")).contains("2 servidores").contains("6 rubricas");
        // na trilha, o detalhe da consulta individual traz so a matricula e o CPF mascarado
        String individual = (String) acoes.get(acoes.size() - 1).get("detalhe");
        assertThat(individual).contains("***.456.789-**").doesNotContain("123.456.789-09").doesNotContain("12345678909");
    }
}
