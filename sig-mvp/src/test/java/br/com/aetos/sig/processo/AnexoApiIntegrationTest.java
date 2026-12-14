package br.com.aetos.sig.processo;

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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Anexos de processo: envio, visualizacao inline, auditoria e, principalmente, isolamento entre municipios. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class AnexoApiIntegrationTest extends IntegrationTestBase {

    private static final byte[] PDF = "%PDF-1.4\n1 0 obj<<>>endobj\ntrailer<<>>\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate app;

    private static RequestPostProcessor token(UUID tenant, String... papeis) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()).claim("email", "gestor@teste.gov.br")
                        .claim("roles", List.of(papeis)).claim("tenant_id", tenant.toString()))
                .authorities(AuthorityUtils.createAuthorityList(Arrays.stream(papeis).map(p -> "ROLE_" + p).toArray(String[]::new)));
    }

    private UUID processo(UUID tenant, String numero) {
        UUID id = UUID.randomUUID();
        adminJdbc().update("""
                INSERT INTO processo (id, tenant_id, numero, tipo, assunto, prioridade, status_atual, mesa_atual, entrou_na_mesa_em)
                VALUES (?, ?, ?, 'ADITIVO', 'Aditivo de teste', 'NORMAL', 'EM_ANALISE', 'GABINETE', ?)""",
                id, tenant, numero, Timestamp.from(Instant.now()));
        return id;
    }

    private static MockMultipartFile arquivo(String nome, byte[] dados) {
        return new MockMultipartFile("arquivo", nome, "application/octet-stream", dados);
    }

    private UUID enviar(UUID tenant, UUID processo, String nome, byte[] dados) throws Exception {
        String corpo = mvc.perform(multipart("/api/v1/processos/{id}/anexos", processo).file(arquivo(nome, dados)).with(token(tenant, "PREFEITO")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(corpo, "$.id"));
    }

    private static String sha256(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    @Test
    @DisplayName("enviar: guarda o arquivo com o hash, lista nos metadados e registra ANEXO_ENVIADO na auditoria")
    void enviar() throws Exception {
        UUID p = processo(TENANT_A, "2026/0001");
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("parecer final.pdf", PDF)).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.nomeArquivo").value("parecer final.pdf"))
                .andExpect(jsonPath("$.contentType").value("application/pdf"))
                .andExpect(jsonPath("$.tamanhoBytes").value(PDF.length))
                .andExpect(jsonPath("$.hashSha256").value(sha256(PDF)))
                .andExpect(jsonPath("$.visualizavel").value(true))
                .andExpect(jsonPath("$.enviadoPor").value("gestor@teste.gov.br"));

        assertThat(adminJdbc().queryForObject("SELECT dados_blob FROM processo_anexo WHERE processo_id = ?", byte[].class, p)).isEqualTo(PDF);
        mvc.perform(get("/api/v1/processos/{id}/anexos", p).with(token(TENANT_A, "FISCAL")))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));

        var log = adminJdbc().queryForList("SELECT acao, entidade, entidade_id, usuario_email, detalhe FROM auditoria_log WHERE tenant_id = ?", TENANT_A);
        assertThat(log).hasSize(1);
        assertThat(log.get(0)).containsEntry("acao", "ANEXO_ENVIADO").containsEntry("entidade", "PROCESSO")
                .containsEntry("entidade_id", p).containsEntry("usuario_email", "gestor@teste.gov.br");
        assertThat((String) log.get(0).get("detalhe")).contains("parecer final.pdf").contains(sha256(PDF));
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM auditoria_log WHERE tenant_id = ?", Integer.class, TENANT_B)).isZero();
    }

    @Test
    @DisplayName("download: inline so para PDF e imagem; o resto sempre como anexo; nunca em cache e sem script")
    void download() throws Exception {
        UUID p = processo(TENANT_A, "2026/0002");
        UUID pdf = enviar(TENANT_A, p, "doc.pdf", PDF);
        UUID png = enviar(TENANT_A, p, "foto.png", PNG);
        UUID txt = enviar(TENANT_A, p, "nota.txt", "ola".getBytes(StandardCharsets.UTF_8));

        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", p, pdf).param("inline", "true").with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf")).andExpect(content().bytes(PDF))
                .andExpect(header().string("Content-Disposition", containsString("inline")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(header().string("Cache-Control", containsString("no-store")));
        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", p, pdf).with(token(TENANT_A, "PREFEITO")))
                .andExpect(header().string("Content-Disposition", containsString("attachment")));
        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", p, png).param("inline", "true").with(token(TENANT_A, "PREFEITO")))
                .andExpect(content().contentType("image/png")).andExpect(header().string("Content-Disposition", containsString("inline")));
        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", p, txt).param("inline", "true").with(token(TENANT_A, "PREFEITO")))
                .andExpect(header().string("Content-Disposition", containsString("attachment")));
    }

    @Test
    @DisplayName("ISOLAMENTO: anexo do municipio A nao e lido, listado nem alterado pelo municipio B")
    void outroMunicipioNaoLe() throws Exception {
        UUID pA = processo(TENANT_A, "2026/0003");
        UUID anexoA = enviar(TENANT_A, pA, "sigiloso.pdf", PDF);
        UUID pB = processo(TENANT_B, "2026/0003");

        // B pede o anexo de A pela rota do processo de A, e pela rota do proprio processo
        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", pA, anexoA).with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", pB, anexoA).with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processos/{id}/anexos", pA).with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", pA).file(arquivo("intruso.pdf", PDF)).with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processos/{id}/anexos", pB).with(token(TENANT_B, "PREFEITO"))).andExpect(jsonPath("$", hasSize(0)));
        // outro PROCESSO do mesmo municipio tambem nao serve o anexo
        UUID outro = processo(TENANT_A, "2026/0004");
        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", outro, anexoA).with(token(TENANT_A, "PREFEITO"))).andExpect(status().isNotFound());
        // A continua lendo o seu
        mvc.perform(get("/api/v1/processos/{id}/anexos/{a}/download", pA, anexoA).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(content().bytes(PDF));
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM processo_anexo", Integer.class)).isEqualTo(1);

        // e o banco barra mesmo sem a aplicacao no caminho (RLS FORCE)
        assertThat(comoTenant(TENANT_B, () -> app.queryForObject("SELECT count(*) FROM processo_anexo", Integer.class))).isZero();
        assertThat(comoTenant(TENANT_A, () -> app.queryForObject("SELECT count(*) FROM processo_anexo", Integer.class))).isEqualTo(1);
        assertThat(semTenant(() -> app.queryForObject("SELECT count(*) FROM processo_anexo", Integer.class))).isZero();
        assertThatThrownBy(() -> comoTenantVoid(TENANT_B, () -> app.update(
                "INSERT INTO processo_anexo (tenant_id, processo_id, nome_arquivo, content_type, tamanho_bytes, hash_sha256, dados_blob) VALUES (?, ?, 'x.pdf', 'application/pdf', 1, ?, ?)",
                TENANT_A, pA, "0".repeat(64), new byte[] {1}))).hasStackTraceContaining("row-level security");
        var estado = adminJdbc().queryForMap("SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname = 'processo_anexo'");
        assertThat(estado.values()).containsOnly(true);
    }

    @Test
    @DisplayName("anexo e imutavel: o app nao altera nem apaga")
    void imutavel() throws Exception {
        UUID p = processo(TENANT_A, "2026/0005");
        enviar(TENANT_A, p, "a.pdf", PDF);
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update("UPDATE processo_anexo SET nome_arquivo = 'b.pdf'"))).hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> app.update("DELETE FROM processo_anexo"))).hasStackTraceContaining("permission denied");
    }

    @Test
    @DisplayName("validacao: tipo fora da lista, conteudo que nao combina, vazio, grande demais, limite por processo")
    void validacao() throws Exception {
        UUID p = processo(TENANT_A, "2026/0006");
        var q = token(TENANT_A, "PREFEITO");
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("virus.exe", PDF)).with(q)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("ANEXO_TIPO"));
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("pagina.html", "<script>x</script>".getBytes())).with(q)).andExpect(status().isUnprocessableEntity());
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("falso.pdf", "<script>alert(1)</script>".getBytes())).with(q)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("ANEXO_TIPO"));
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("vazio.pdf", new byte[0])).with(q)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("ANEXO_VAZIO"));
        byte[] grande = new byte[(int) AnexoService.TAMANHO_MAXIMO + 1];
        System.arraycopy(PDF, 0, grande, 0, PDF.length);
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("grande.pdf", grande)).with(q)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("ANEXO_GRANDE"));
        // nome com caminho: so o nome fica
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("../../etc/passwd.pdf", PDF)).with(q)).andExpect(status().isCreated()).andExpect(jsonPath("$.nomeArquivo").value("passwd.pdf"));
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM processo_anexo", Integer.class)).isEqualTo(1);
        assertThat(adminJdbc().queryForObject("SELECT count(*) FROM auditoria_log WHERE acao = 'ANEXO_ENVIADO'", Integer.class)).as("so o que foi aceito e auditado").isEqualTo(1);

        for (int i = 0; i < AnexoService.MAX_POR_PROCESSO - 1; i++) {
            adminJdbc().update("INSERT INTO processo_anexo (tenant_id, processo_id, nome_arquivo, content_type, tamanho_bytes, hash_sha256, dados_blob) VALUES (?, ?, 'x.pdf', 'application/pdf', 1, ?, ?)",
                    TENANT_A, p, "0".repeat(64), new byte[] {1});
        }
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("mais.pdf", PDF)).with(q)).andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.codigo").value("ANEXO_LIMITE"));
    }

    @Test
    @DisplayName("papeis: FINANCEIRO 403, sem login 401; processo inexistente 404")
    void papeis() throws Exception {
        UUID p = processo(TENANT_A, "2026/0007");
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(arquivo("a.pdf", PDF)).with(token(TENANT_A, "FINANCEIRO"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/processos/{id}/anexos", p).with(token(TENANT_A, "FINANCEIRO"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/processos/{id}/anexos", p)).andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/v1/processos/{id}/anexos", UUID.randomUUID()).file(arquivo("a.pdf", PDF)).with(token(TENANT_A, "PREFEITO"))).andExpect(status().isNotFound());
    }
}
