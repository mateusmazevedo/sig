package br.com.aetos.sig.auditoria;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.processo.Processo;
import br.com.aetos.sig.processo.ProcessoService;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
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

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trilha de auditoria (append-only, isolada por municipio, gravada em despacho, assinatura e carga) e Dossie TCE
 * (PDF cronologico de processo e de contrato, com codigo de integridade).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = "sig.anti-gaveta.ativo=false")
@AutoConfigureMockMvc
class AuditoriaDossieIntegrationTest extends IntegrationTestBase {

    private static final LocalDate HOJE = LocalDate.now(ZoneId.of("America/Sao_Paulo"));

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ProcessoService processos;
    @Autowired
    private JdbcTemplate app;      // sig_app: o que a aplicacao enxerga (com RLS)

    private static RequestPostProcessor token(UUID tenant, UUID usuario, String... papeis) {
        return jwt().jwt(j -> j.subject(usuario.toString()).claim("email", "gestor@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private UUID abrir(UUID tenant, String numero, String status, String mesa) {
        return comoTenant(tenant, () -> processos.abrir(numero, "ADITIVO", "Aditivo de teste " + numero,
                Processo.Prioridade.NORMAL, status, mesa).getId());
    }

    private List<Map<String, Object>> auditoriaDe(UUID tenant) {
        return adminJdbc().queryForList("SELECT * FROM auditoria_log WHERE tenant_id = ? ORDER BY data_hora, id", tenant);
    }

    private static String texto(byte[] pdf) throws Exception {
        PdfReader leitor = new PdfReader(pdf);
        PdfTextExtractor ex = new PdfTextExtractor(leitor);
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= leitor.getNumberOfPages(); i++) sb.append(ex.getTextFromPage(i)).append('\n');
        return sb.toString().replace(' ', ' ');
    }

    private static final String ENVIAR = "{\"acao\":\"ENVIAR\"}";

    // ------------------------------------------------------------------ auditoria

    @Test
    @DisplayName("despacho: tramitar grava auditoria_log com quem, o que, em qual processo e a mudanca de status")
    void despachoGravaAuditoria() throws Exception {
        UUID gestor = criarUsuario(TENANT_A, "gestor@a.gov.br", "senha-forte-1", null, "GESTOR_CONTRATO");
        UUID id = abrir(TENANT_A, "2026/0100", "ELABORACAO", "GESTAO_CONTRATOS");

        mvc.perform(post("/api/v1/processos/{id}/tramitar", id).contentType(MediaType.APPLICATION_JSON).content(ENVIAR)
                        .with(token(TENANT_A, gestor, "GESTOR_CONTRATO")))
                .andExpect(status().isOk());

        var linhas = auditoriaDe(TENANT_A);
        assertThat(linhas).hasSize(1);
        var l = linhas.get(0);
        assertThat(l.get("acao")).isEqualTo("DESPACHO");
        assertThat(l.get("entidade")).isEqualTo("PROCESSO");
        assertThat(l.get("entidade_id")).isEqualTo(id);
        assertThat(l.get("usuario_id")).isEqualTo(gestor);
        assertThat(l.get("usuario_email")).isEqualTo("gestor@teste.gov.br");
        assertThat((String) l.get("detalhe")).contains("ENVIAR").contains("ELABORACAO").contains("PARECER_JURIDICO");
    }

    @Test
    @DisplayName("despacho recusado (sem o papel): nada e gravado na trilha — nao existe log de acao que nao aconteceu")
    void despachoRecusadoNaoGravaAuditoria() throws Exception {
        UUID fiscal = criarUsuario(TENANT_A, "fiscal@a.gov.br", "senha-forte-1", null, "FISCAL");
        UUID id = abrir(TENANT_A, "2026/0101", "ELABORACAO", "GESTAO_CONTRATOS");

        mvc.perform(post("/api/v1/processos/{id}/tramitar", id).contentType(MediaType.APPLICATION_JSON).content(ENVIAR)
                        .with(token(TENANT_A, fiscal, "FISCAL")))
                .andExpect(status().isForbidden());
        assertThat(auditoriaDe(TENANT_A)).isEmpty();
    }

    @Test
    @DisplayName("assinatura em lote: criar e autorizar gravam um evento por processo, com versao e hash do documento")
    void assinaturaGravaAuditoria() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        UUID id = abrir(TENANT_A, "2026/0102", "AGUARDANDO_ASSINATURA", "GABINETE");
        String hash = "a".repeat(64);
        adminJdbc().update("UPDATE processo SET hash_documento = ? WHERE id = ?", hash, id);

        mvc.perform(post("/api/v1/lotes-assinatura").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"processoIds\":[\"" + id + "\"]}").with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isCreated());
        UUID lote = adminJdbc().queryForObject("SELECT id FROM assinatura_lote WHERE tenant_id = ?", UUID.class, TENANT_A);
        mvc.perform(post("/api/v1/lotes-assinatura/{id}/autorizar", lote).with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk());

        var acoes = auditoriaDe(TENANT_A).stream().map(r -> (String) r.get("acao")).toList();
        assertThat(acoes).containsExactly("ASSINATURA_LOTE_CRIADO", "ASSINATURA_LOTE_AUTORIZADO");
        var criado = auditoriaDe(TENANT_A).get(0);
        assertThat(criado.get("entidade_id")).isEqualTo(id);
        assertThat((String) criado.get("detalhe")).contains(lote.toString()).contains(hash);
    }

    @Test
    @DisplayName("upload: a carga de planilha grava CARGA_ARQUIVO com o hash do arquivo, ligado a importacao_carga")
    void uploadGravaAuditoria() throws Exception {
        UUID prefeito = criarUsuario(TENANT_A, "prefeito@a.gov.br", "senha-forte-1", null, "PREFEITO");
        byte[] csv = "tributo;faixa_atraso;bairro;qtd_inscricoes;saldo_aberto\nIPTU;ate 90 dias;Centro;10;1000,00\n".getBytes();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/importacao/carga")
                        .file(new org.springframework.mock.web.MockMultipartFile("arquivo", "divida.csv", "text/csv", csv))
                        .param("modulo", "DIVIDA_ATIVA").param("competencia", "2026-11")
                        .with(token(TENANT_A, prefeito, "PREFEITO")))
                .andExpect(status().isOk());

        var linhas = auditoriaDe(TENANT_A);
        assertThat(linhas).hasSize(1);
        UUID carga = adminJdbc().queryForObject("SELECT id FROM importacao_carga WHERE tenant_id = ?", UUID.class, TENANT_A);
        assertThat(linhas.get(0).get("acao")).isEqualTo("CARGA_ARQUIVO");
        assertThat(linhas.get(0).get("entidade")).isEqualTo("IMPORTACAO_CARGA");
        assertThat(linhas.get(0).get("entidade_id")).isEqualTo(carga);
        assertThat((String) linhas.get(0).get("detalhe")).contains("divida.csv").contains("sha256").contains("1 importadas");
    }

    @Test
    @DisplayName("isolamento: o municipio B nao ve nem grava na trilha do A (RLS com FORCE, via sig_app)")
    void trilhaIsoladaPorTenant() {
        UUID gestor = criarUsuario(TENANT_A, "gestor@a.gov.br", "senha-forte-1", null, "GESTOR_CONTRATO");
        adminJdbc().update("INSERT INTO auditoria_log (tenant_id, acao, entidade, entidade_id, usuario_id, detalhe) VALUES (?, 'DESPACHO', 'PROCESSO', ?, ?, 'a')",
                TENANT_A, UUID.randomUUID(), gestor);
        adminJdbc().update("INSERT INTO auditoria_log (tenant_id, acao, entidade, entidade_id, detalhe) VALUES (?, 'DESPACHO', 'PROCESSO', ?, 'b')",
                TENANT_B, UUID.randomUUID());

        assertThat(comoTenant(TENANT_A, () -> app.queryForList("SELECT detalhe FROM auditoria_log", String.class))).containsExactly("a");
        assertThat(comoTenant(TENANT_B, () -> app.queryForList("SELECT detalhe FROM auditoria_log", String.class))).containsExactly("b");
        assertThat(semTenant(() -> app.queryForObject("SELECT count(*) FROM auditoria_log", Integer.class))).isZero();

        // WITH CHECK: o tenant A nao consegue gravar uma linha em nome do B
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update(
                "INSERT INTO auditoria_log (tenant_id, acao, entidade) VALUES (?, 'X', 'PROCESSO')", TENANT_B)))
                .hasStackTraceContaining("row-level security");

        var estado = adminJdbc().queryForMap("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname = 'auditoria_log'");
        assertThat(estado.get("relrowsecurity")).isEqualTo(true);
        assertThat(estado.get("relforcerowsecurity")).isEqualTo(true);
        var divida = adminJdbc().queryForMap("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname = 'divida_ativa'");
        assertThat(divida.get("relrowsecurity")).isEqualTo(true);
        assertThat(divida.get("relforcerowsecurity")).isEqualTo(true);
    }

    @Test
    @DisplayName("append-only: nem a aplicacao (sem privilegio) nem o dono (trigger) alteram ou apagam a trilha")
    void trilhaImutavel() {
        adminJdbc().update("INSERT INTO auditoria_log (tenant_id, acao, entidade, detalhe) VALUES (?, 'DESPACHO', 'PROCESSO', 'original')", TENANT_A);

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update("UPDATE auditoria_log SET detalhe = 'adulterado'")))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update("DELETE FROM auditoria_log")))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.execute("TRUNCATE auditoria_log")))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> adminJdbc().update("UPDATE auditoria_log SET detalhe = 'adulterado'"))
                .hasStackTraceContaining("append-only");
        assertThatThrownBy(() -> adminJdbc().update("DELETE FROM auditoria_log"))
                .hasStackTraceContaining("append-only");
        assertThat(auditoriaDe(TENANT_A).get(0).get("detalhe")).isEqualTo("original");
    }

    // ------------------------------------------------------------------ dossie TCE: processo

    @Test
    @DisplayName("dossie do processo: PDF com identificacao, cada despacho (quem/quando), auditoria e codigo de integridade")
    void dossieDoProcesso() throws Exception {
        UUID gestor = criarUsuario(TENANT_A, "gestor@a.gov.br", "senha-forte-1", null, "GESTOR_CONTRATO");
        UUID id = abrir(TENANT_A, "2026/0200", "ELABORACAO", "GESTAO_CONTRATOS");
        mvc.perform(post("/api/v1/processos/{id}/tramitar", id).contentType(MediaType.APPLICATION_JSON).content(ENVIAR)
                .with(token(TENANT_A, gestor, "GESTOR_CONTRATO"))).andExpect(status().isOk());

        var resposta = mvc.perform(get("/api/v1/processos/{id}/dossie-tce", id).with(token(TENANT_A, gestor, "GESTOR_CONTRATO")))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Disposition", org.hamcrest.Matchers.containsString("dossie-tce-processo-2026-0200.pdf")))
                .andReturn().getResponse();
        assertThat(resposta.getContentType()).isEqualTo("application/pdf");
        String t = texto(resposta.getContentAsByteArray());

        assertThat(t).contains("Dossiê TCE").contains("2026/0200").contains("Aditivo de teste 2026/0200");
        assertThat(t).as("cada despacho: acao, quem despachou e a mudanca de mesa")
                .contains("ENVIAR").contains("Usuario gestor@a.gov.br").contains("GESTAO_CONTRATOS").contains("PROCURADORIA");
        assertThat(t).as("trilha de auditoria").contains("DESPACHO").contains("gestor@teste.gov.br");
        assertThat(t).as("fecho de integridade").contains("Código de integridade").containsPattern("[0-9a-f]{64}");

        // a emissao do dossie fica registrada na trilha
        var acoes = auditoriaDe(TENANT_A).stream().map(r -> (String) r.get("acao")).toList();
        assertThat(acoes).containsExactly("DESPACHO", "DOSSIE_TCE");

        // e a segunda emissao ja mostra a primeira
        String t2 = texto(mvc.perform(get("/api/v1/processos/{id}/dossie-tce", id).with(token(TENANT_A, gestor, "GESTOR_CONTRATO")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(t2).contains("DOSSIE_TCE");
    }

    @Test
    @DisplayName("dossie do processo: de outro municipio e 404; sem login 401; perfil de empresa 403")
    void dossieIsoladoEProtegido() throws Exception {
        UUID gestorB = criarUsuario(TENANT_B, "gestor@b.gov.br", "senha-forte-1", null, "GESTOR_CONTRATO");
        UUID idA = abrir(TENANT_A, "2026/0300", "ELABORACAO", "GESTAO_CONTRATOS");

        mvc.perform(get("/api/v1/processos/{id}/dossie-tce", idA).with(token(TENANT_B, gestorB, "GESTOR_CONTRATO")))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processos/{id}/dossie-tce", idA)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/processos/{id}/dossie-tce", idA).with(token(TENANT_A, UUID.randomUUID(), "TERCEIRIZADA")))
                .andExpect(status().isForbidden());
        assertThat(auditoriaDe(TENANT_A)).as("pedido barrado nao emite nem registra dossie").isEmpty();
        assertThat(auditoriaDe(TENANT_B)).isEmpty();
    }

    // ------------------------------------------------------------------ dossie TCE: contrato

    @Test
    @DisplayName("dossie do contrato: ficha, processos vinculados com a tramitacao e a trilha; outro municipio: 404")
    void dossieDoContrato() throws Exception {
        UUID gestor = criarUsuario(TENANT_A, "gestor@a.gov.br", "senha-forte-1", null, "GESTOR_CONTRATO");
        UUID contrato = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO contrato (id, tenant_id, numero, ano, modalidade, objeto, tipo_objeto, mao_de_obra_dedicada,
                    secretaria_codigo, secretaria_nome, fornecedor_cnpj, fornecedor_razao_social, valor_inicial, valor_atual,
                    acrescimo_acumulado, limite_acrescimo_pct, data_assinatura, vigencia_inicio, vigencia_fim_original,
                    vigencia_fim_atual)
                VALUES (?, ?, '0777', 2026, 'PREGAO', 'Coleta de residuos', 'SERVICO_CONTINUO', false, 'SEMAU', 'Meio Ambiente',
                    '11222333000181', 'Ecoserv Coleta S/A', 1000000, 1000000, 0, 25, ?, ?, ?, ?)""",
                contrato, TENANT_A, HOJE.minusYears(1), HOJE.minusYears(1), HOJE.plusDays(100), HOJE.plusDays(100));
        UUID processo = abrir(TENANT_A, "2026/0400", "ELABORACAO", "GESTAO_CONTRATOS");
        adminJdbc().update("UPDATE processo SET contrato_id = ? WHERE id = ?", contrato, processo);
        mvc.perform(post("/api/v1/processos/{id}/tramitar", processo).contentType(MediaType.APPLICATION_JSON).content(ENVIAR)
                .with(token(TENANT_A, gestor, "GESTOR_CONTRATO"))).andExpect(status().isOk());

        String t = texto(mvc.perform(get("/api/v1/contratos/{id}/dossie-tce", contrato).with(token(TENANT_A, gestor, "PREFEITO")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(t).contains("Dossiê TCE").contains("0777/2026").contains("Coleta de residuos").contains("Ecoserv Coleta S/A")
                .contains("2026/0400").contains("PROCURADORIA").contains("DESPACHO").contains("Código de integridade");
        assertThat(auditoriaDe(TENANT_A).stream().map(r -> (String) r.get("acao")).toList()).contains("DOSSIE_TCE");

        UUID gestorB = criarUsuario(TENANT_B, "gestor@b.gov.br", "senha-forte-1", null, "GESTOR_CONTRATO");
        mvc.perform(get("/api/v1/contratos/{id}/dossie-tce", contrato).with(token(TENANT_B, gestorB, "PREFEITO")))
                .andExpect(status().isNotFound());
    }
}
