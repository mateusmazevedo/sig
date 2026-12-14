package br.com.aetos.sig.processo;

import br.com.aetos.sig.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /processos/{id}/auditoria: cronologia do processo, somente leitura, isolada por municipio. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class TrilhaAuditoriaApiIntegrationTest extends IntegrationTestBase {

    private static final byte[] PDF = "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.ISO_8859_1);

    @Autowired
    private MockMvc mvc;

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

    private void evento(UUID tenant, UUID processo, String acao, String detalhe, Instant quando) {
        adminJdbc().update("""
                INSERT INTO auditoria_log (tenant_id, acao, entidade, entidade_id, usuario_email, detalhe, data_hora)
                VALUES (?, ?, 'PROCESSO', ?, 'quem@teste.gov.br', ?, ?)""", tenant, acao, processo, detalhe, Timestamp.from(quando));
    }

    @Test
    @DisplayName("cronologia exata: eventos do processo em ordem, com categoria para o icone; anexo enviado entra sozinho")
    void cronologia() throws Exception {
        UUID p = processo(TENANT_A, "2026/0100");
        Instant t = Instant.parse("2026-12-01T10:00:00Z");
        evento(TENANT_A, p, "DESPACHO", "Enviou para a Procuradoria", t.plusSeconds(60));
        evento(TENANT_A, p, "ASSINATURA_LOTE_CRIADO", "Lote criado", t.plusSeconds(120));
        evento(TENANT_A, p, "DOSSIE_TCE", "Dossiê emitido", t.plusSeconds(180));
        evento(TENANT_A, p, "ASSINATURA_LOTE_AUTORIZADO", "Lote autorizado", t);   // o mais antigo, inserido por ultimo

        mvc.perform(multipart("/api/v1/processos/{id}/anexos", p).file(new MockMultipartFile("arquivo", "doc.pdf", "application/pdf", PDF)).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/v1/processos/{id}/auditoria", p).with(token(TENANT_A, "FISCAL")))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[0].acao").value("ASSINATURA_LOTE_AUTORIZADO"))
                .andExpect(jsonPath("$[0].categoria").value("ASSINATURA"))
                .andExpect(jsonPath("$[1].categoria").value("DESPACHO"))
                .andExpect(jsonPath("$[1].usuarioEmail").value("quem@teste.gov.br"))
                .andExpect(jsonPath("$[2].categoria").value("ASSINATURA"))
                .andExpect(jsonPath("$[3].categoria").value("DOSSIE"))
                .andExpect(jsonPath("$[3].descricao").value("Dossiê TCE emitido"))
                .andExpect(jsonPath("$[4].acao").value("ANEXO_ENVIADO"))
                .andExpect(jsonPath("$[4].categoria").value("ANEXO"))
                .andExpect(jsonPath("$[4].detalhe").value(containsString("doc.pdf")));
    }

    @Test
    @DisplayName("ISOLAMENTO: a trilha do municipio A nao aparece para o B (404 no processo de A; trilha propria so com o que e dele)")
    void outroMunicipioNaoVe() throws Exception {
        UUID pA = processo(TENANT_A, "2026/0101");
        evento(TENANT_A, pA, "DESPACHO", "segredo do municipio A", Instant.now());
        UUID pB = processo(TENANT_B, "2026/0101");
        evento(TENANT_B, pB, "DESPACHO", "evento do municipio B", Instant.now());

        mvc.perform(get("/api/v1/processos/{id}/auditoria", pA).with(token(TENANT_B, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/processos/{id}/auditoria", pB).with(token(TENANT_B, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].detalhe").value("evento do municipio B"));
        mvc.perform(get("/api/v1/processos/{id}/auditoria", pA).with(token(TENANT_A, "PREFEITO")))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].detalhe").value("segredo do municipio A"));
        // evento de A apontando para o processo de B (dado corrompido) tambem nao vaza: o tenant do evento manda
        evento(TENANT_A, pB, "DESPACHO", "evento cruzado de A", Instant.now());
        mvc.perform(get("/api/v1/processos/{id}/auditoria", pB).with(token(TENANT_B, "PREFEITO")))
                .andExpect(jsonPath("$", hasSize(1))).andExpect(jsonPath("$[0].detalhe").value("evento do municipio B"));
    }

    @Test
    @DisplayName("papeis: FINANCEIRO 403, sem login 401, processo inexistente 404; so GET (a trilha nao se escreve pela API)")
    void papeis() throws Exception {
        UUID p = processo(TENANT_A, "2026/0102");
        mvc.perform(get("/api/v1/processos/{id}/auditoria", p).with(token(TENANT_A, "FINANCEIRO"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/processos/{id}/auditoria", p)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/processos/{id}/auditoria", UUID.randomUUID()).with(token(TENANT_A, "PREFEITO"))).andExpect(status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/processos/{id}/auditoria", p).with(token(TENANT_A, "PREFEITO")).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()))
                .andExpect(status().is4xxClientError());
    }
}
