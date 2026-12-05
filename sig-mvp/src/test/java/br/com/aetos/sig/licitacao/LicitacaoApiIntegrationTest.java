package br.com.aetos.sig.licitacao;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.fiscal.FiscalTestDados;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ciclo de compras: tempo medio por etapa, gargalos, avanco de etapa, escopo por secretaria e isolamento por municipio. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class LicitacaoApiIntegrationTest extends IntegrationTestBase {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate app;

    private static RequestPostProcessor token(UUID tenant, UUID secretaria, String... papeis) {
        return jwt().jwt(j -> {
                    j.subject(UUID.randomUUID().toString()).claim("email", "gestor@teste.gov.br")
                            .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString());
                    if (secretaria != null) j.claim("secretaria_id", secretaria.toString());
                })
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return token(tenant, null, papeis);
    }

    private static Timestamp ha(int dias) {
        return Timestamp.from(Instant.now().minus(dias, ChronoUnit.DAYS).minus(1, ChronoUnit.HOURS));
    }

    /** Cria a licitacao ja na etapa atual (aberta ha {@code diasNaEtapa} dias) e devolve o id. */
    private UUID licitacao(UUID tenant, String numero, String etapa, int diasNaEtapa, UUID secretaria) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("INSERT INTO licitacao (id, tenant_id, numero, objeto, modalidade, etapa_atual, valor_estimado, secretaria_id) VALUES (?, ?, ?, ?, 'PREGAO', ?, 1000000, ?)",
                id, tenant, numero, "Objeto " + numero, etapa, secretaria);
        adminJdbc().update("INSERT INTO licitacao_etapa (tenant_id, licitacao_id, etapa, entrou_em) VALUES (?, ?, ?, ?)",
                tenant, id, etapa, ha(diasNaEtapa));
        return id;
    }

    /** Uma passagem JA ENCERRADA de {@code dias} dias por uma etapa (historico que sustenta a media). */
    private void passagem(UUID tenant, UUID licitacao, String etapa, int dias) {
        adminJdbc().update("INSERT INTO licitacao_etapa (tenant_id, licitacao_id, etapa, entrou_em, saiu_em) VALUES (?, ?, ?, ?, ?)",
                tenant, licitacao, etapa, ha(60 + dias), ha(60));
    }

    @Test
    @DisplayName("painel: tempo medio por etapa, gargalo 'Travado no Parecer Juridico' e contagem por etapa")
    void painelComGargalos() throws Exception {
        UUID a = licitacao(TENANT_A, "PE-001", "PARECER_JURIDICO", 20, null);
        UUID b = licitacao(TENANT_A, "PE-002", "PARECER_JURIDICO", 3, null);
        licitacao(TENANT_A, "PE-003", "EDITAL", 2, null);
        UUID c = licitacao(TENANT_A, "PE-004", "DFD", 1, null);
        for (int dias : new int[] {5, 6, 7}) passagem(TENANT_A, c, "PARECER_JURIDICO", dias);   // media 6 -> limite 9

        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.resumo.emAndamento").value(4))
                .andExpect(jsonPath("$.resumo.travadas").value(1))
                .andExpect(jsonPath("$.resumo.valorEmAndamento").value(4000000.0))
                .andExpect(jsonPath("$.etapas", hasSize(7)))
                .andExpect(jsonPath("$.etapas[3].etapa").value("PARECER_JURIDICO"))
                .andExpect(jsonPath("$.etapas[3].emAndamento").value(2))
                .andExpect(jsonPath("$.etapas[3].travadas").value(1))
                .andExpect(jsonPath("$.etapas[3].tempoMedioDias").value(6.0))
                .andExpect(jsonPath("$.etapas[3].amostras").value(3))
                .andExpect(jsonPath("$.etapas[3].limiteDias").value(9))
                .andExpect(jsonPath("$.etapas[4].tempoMedioDias").doesNotExist())
                .andExpect(jsonPath("$.etapas[4].limiteDias").value(8))
                .andExpect(jsonPath("$.gargalos", hasSize(1)))
                .andExpect(jsonPath("$.gargalos[0]").value("1 compra travada em Parecer Jurídico (a pior há 20 dias)"))
                // travadas primeiro
                .andExpect(jsonPath("$.itens[0].numero").value("PE-001"))
                .andExpect(jsonPath("$.itens[0].travada").value(true))
                .andExpect(jsonPath("$.itens[0].diasNaEtapa").value(20))
                .andExpect(jsonPath("$.itens[0].mensagem").value("Travado em Parecer Jurídico há 20 dias (o normal é até 9)"))
                .andExpect(jsonPath("$.itens[?(@.numero=='PE-002')].travada").value(org.hamcrest.Matchers.contains(false)));
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("isolamento: cada municipio ve so as proprias compras e o proprio historico")
    void isolamento() throws Exception {
        licitacao(TENANT_A, "A-1", "ETP", 2, null);
        licitacao(TENANT_B, "B-1", "EDITAL", 2, null);
        licitacao(TENANT_B, "B-2", "EDITAL", 2, null);

        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_A, "PREFEITO")))
                .andExpect(jsonPath("$.itens", hasSize(1))).andExpect(jsonPath("$.itens[0].numero").value("A-1"));
        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_B, "CONTROLE_INTERNO")))
                .andExpect(jsonPath("$.itens", hasSize(2)));
        assertThat(comoTenant(TENANT_A, () -> app.queryForObject("SELECT count(*) FROM licitacao", Integer.class))).isEqualTo(1);
        assertThat(semTenant(() -> app.queryForObject("SELECT count(*) FROM licitacao", Integer.class))).isZero();
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update(
                "INSERT INTO licitacao (tenant_id, numero, objeto, modalidade, valor_estimado) VALUES (?, 'X', 'x', 'PREGAO', 1)", TENANT_B)))
                .hasStackTraceContaining("row-level security");
        for (String t : List.of("licitacao", "licitacao_etapa", "simulacao_cenario")) {
            var estado = adminJdbc().queryForMap("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname = ?", t);
            assertThat(estado.values()).as(t).containsOnly(true);
        }
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update("DELETE FROM licitacao")))
                .hasStackTraceContaining("permission denied");
    }

    @Test
    @DisplayName("escopo: usuario de secretaria ve e abre so as compras da propria; a de outra e 404")
    void escopoPorSecretaria() throws Exception {
        UUID edu = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "EDU", "Educação");
        UUID sau = FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "SAU", "Saúde");
        licitacao(TENANT_A, "EDU-1", "ETP", 2, edu);
        UUID dela = licitacao(TENANT_A, "SAU-1", "ETP", 2, sau);

        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(jsonPath("$.itens", hasSize(1))).andExpect(jsonPath("$.itens[0].numero").value("EDU-1"))
                .andExpect(jsonPath("$.resumo.emAndamento").value(1));
        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", dela).with(token(TENANT_A, edu, "SECRETARIO"))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/licitacoes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"numero\":\"N-1\",\"objeto\":\"x\",\"modalidade\":\"PREGAO\",\"valorEstimado\":10,\"secretariaId\":\"" + sau + "\"}")
                        .with(token(TENANT_A, edu, "SECRETARIO")))
                .andExpect(status().isForbidden());
        // sem secretaria atribuida: falha fechada
        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_A, "SECRETARIO")))
                .andExpect(jsonPath("$.itens", hasSize(0)));
        // o prefeito ve todas
        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_A, "PREFEITO"))).andExpect(jsonPath("$.itens", hasSize(2)));
    }

    @Test
    @DisplayName("papeis: FISCAL nao enxerga; so gestao cria e avanca; sem login 401")
    void papeis() throws Exception {
        UUID id = licitacao(TENANT_A, "P-1", "ETP", 1, null);
        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_A, "FISCAL"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/licitacoes")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", id).with(token(TENANT_A, "CONTROLE_INTERNO"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/licitacoes").with(token(TENANT_A, "CONTROLE_INTERNO"))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("criar abre a licitacao na DFD; avancar fecha a etapa e abre a proxima; tudo vai para a auditoria")
    void criarEAvancar() throws Exception {
        mvc.perform(post("/api/v1/licitacoes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"numero\":\"PE-2026/100\",\"objeto\":\"Compra de teste\",\"modalidade\":\"PREGAO\",\"valorEstimado\":250000}")
                        .with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.etapa").value("DFD"))
                .andExpect(jsonPath("$.situacao").value("EM_ANDAMENTO"))
                .andExpect(jsonPath("$.diasNaEtapa").value(0));
        UUID id = adminJdbc().queryForObject("SELECT id FROM licitacao WHERE numero = 'PE-2026/100'", UUID.class);

        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", id).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.etapa").value("ETP"));
        assertThat(adminJdbc().queryForList("SELECT etapa FROM licitacao_etapa WHERE licitacao_id = ? ORDER BY entrou_em, etapa", String.class, id))
                .containsExactlyInAnyOrder("DFD", "ETP");
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM licitacao_etapa WHERE licitacao_id = ? AND saiu_em IS NULL", Integer.class, id))
                .as("sempre uma etapa aberta").isEqualTo(1);

        // duplicada: 422
        mvc.perform(post("/api/v1/licitacoes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"numero\":\"PE-2026/100\",\"objeto\":\"x\",\"modalidade\":\"PREGAO\",\"valorEstimado\":1}")
                        .with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isUnprocessableEntity());
        // modalidade inventada: 422
        mvc.perform(post("/api/v1/licitacoes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"numero\":\"PE-2026/101\",\"objeto\":\"x\",\"modalidade\":\"MAGICA\",\"valorEstimado\":1}")
                        .with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isUnprocessableEntity());

        var acoes = adminJdbc().queryForList("SELECT acao FROM auditoria_log WHERE tenant_id = ? ORDER BY data_hora, id", String.class, TENANT_A);
        assertThat(acoes).containsExactly("LICITACAO_CRIADA", "LICITACAO_AVANCOU");
    }

    @Test
    @DisplayName("homologacao conclui a compra, guarda valor homologado e contrato; depois disso nao avanca mais")
    void homologacao() throws Exception {
        UUID id = licitacao(TENANT_A, "PE-H", "HOMOLOGACAO", 2, null);
        UUID contrato = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO contrato (id, tenant_id, numero, ano, modalidade, objeto, tipo_objeto, mao_de_obra_dedicada,
                    secretaria_codigo, secretaria_nome, fornecedor_cnpj, fornecedor_razao_social, valor_inicial, valor_atual,
                    acrescimo_acumulado, limite_acrescimo_pct, data_assinatura, vigencia_inicio, vigencia_fim_original, vigencia_fim_atual)
                VALUES (?, ?, '0900', 2026, 'PREGAO', 'Objeto', 'SERVICO_CONTINUO', false, 'SEMAU', 'Meio Ambiente',
                    '11222333000181', 'Fornecedor', 900000, 900000, 0, 25, ?, ?, ?, ?)""",
                contrato, TENANT_A, LocalDate.now(ZoneId.of("America/Sao_Paulo")), LocalDate.now(ZoneId.of("America/Sao_Paulo")),
                LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusYears(1), LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusYears(1));

        // contrato de OUTRO municipio nao vale
        UUID contratoB = UUID.randomUUID();
        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valorHomologado\":900000,\"contratoId\":\"" + contratoB + "\"}").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isNotFound());

        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valorHomologado\":900000,\"contratoId\":\"" + contrato + "\"}").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.situacao").value("CONCLUIDA"))
                .andExpect(jsonPath("$.valorHomologado").value(900000.0))
                .andExpect(jsonPath("$.contratoId").value(contrato.toString()))
                .andExpect(jsonPath("$.diasNaEtapa").doesNotExist());
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM licitacao_etapa WHERE licitacao_id = ? AND saiu_em IS NULL", Integer.class, id)).isZero();

        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", id).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("LICITACAO_ENCERRADA"));

        // contrato/valor fora da homologacao: 422
        UUID cedo = licitacao(TENANT_A, "PE-C", "ETP", 1, null);
        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", cedo).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"valorHomologado\":1}").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    @DisplayName("tenant B nao avanca nem referencia processo da compra do A")
    void outroMunicipio() throws Exception {
        UUID doA = licitacao(TENANT_A, "PE-A", "ETP", 1, null);
        mvc.perform(post("/api/v1/licitacoes/{id}/avancar", doA).with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());
        assertThat(adminJdbc().queryForObject("SELECT etapa_atual FROM licitacao WHERE id = ?", String.class, doA)).isEqualTo("ETP");

        mvc.perform(post("/api/v1/licitacoes").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"numero\":\"PE-B\",\"objeto\":\"x\",\"modalidade\":\"PREGAO\",\"valorEstimado\":1,\"processoId\":\"" + UUID.randomUUID() + "\"}")
                        .with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isNotFound());
    }
}
