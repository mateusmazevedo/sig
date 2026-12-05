package br.com.aetos.sig.processo;

import br.com.aetos.sig.IntegrationTestBase;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.web.PaginaResponse;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A maquina de estados do Pilar 3 (Fase A) de ponta a ponta: service + trigger fn_processo_guarda + RLS,
 * com o usuario da aplicacao (sig_app, sem BYPASSRLS), como em producao.
 */
// MOCK (e nao o NONE da base): a cadeia de seguranca HTTP do SecurityConfig exige HttpSecurity no contexto
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = "sig.anti-gaveta.ativo=false")
class ProcessoTramitacaoIntegrationTest extends IntegrationTestBase {

    @Autowired
    ProcessoService service;
    @Autowired
    ProcessoRepository processos;
    @Autowired
    JdbcTemplate jdbc;   // mesma conexao/transacao do tenant corrente

    @AfterEach
    void limparSeguranca() {
        SecurityContextHolder.clearContext();
    }

    private static void logarComo(String... papeis) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(UUID.randomUUID().toString())
                .claim("email", "gestor@teste").claim("roles", List.of(papeis))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private UUID abrirAditivo(UUID tenant, String numero) {
        return comoTenant(tenant, () -> service.abrir(numero, "ADITIVO", "Aditivo de teste",
                Processo.Prioridade.VIP, "ELABORACAO", "GESTAO_CONTRATOS").getId());
    }

    @Test
    @DisplayName("transicao valida: status, mesa, prazo e relogio mudam; a movimentacao nasce na trigger")
    void transicaoValida() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0001");

        Processo p = comoTenant(TENANT_A, () -> service.tramitar(id, "ENVIAR"));

        assertThat(p.getStatusAtual()).isEqualTo("PARECER_JURIDICO");
        assertThat(p.getMesaAtual()).isEqualTo("PROCURADORIA");
        assertThat(p.getAcaoPendente()).as("a trigger consome a acao").isNull();
        assertThat(p.getPrazoFinal()).as("SLA VIP de 24 h").isNotNull();
        List<ProcessoMovimentacao> hist = comoTenant(TENANT_A, () -> service.historico(id));
        assertThat(hist).hasSize(1);
        assertThat(hist.get(0).getDeStatus()).isEqualTo("ELABORACAO");
        assertThat(hist.get(0).getParaStatus()).isEqualTo("PARECER_JURIDICO");
        assertThat(hist.get(0).getMesaAnterior()).isEqualTo("GESTAO_CONTRATOS");
        assertThat(hist.get(0).getTempoNaMesa().isNegative()).isFalse();
        assertThat(hist.get(0).getAtorUsuarioId()).isNotNull();
    }

    @Test
    @DisplayName("acao que nao existe a partir do status e recusada pelo service (422) e nada muda")
    void acaoInexistente() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0002");

        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> service.tramitar(id, "ASSINAR")))
                .isInstanceOf(RegraNegocioException.class)
                .extracting(e -> ((RegraNegocioException) e).getCodigo()).isEqualTo("TRANSICAO_INEXISTENTE");
        assertThat(comoTenant(TENANT_A, () -> service.historico(id))).isEmpty();
    }

    @Test
    @DisplayName("sem o papel da aresta: 403")
    void semPapel() {
        logarComo("FISCAL");
        UUID id = abrirAditivo(TENANT_A, "2026/0003");

        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> service.tramitar(id, "ENVIAR")))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("a TRIGGER barra o atalho mesmo quando o service e contornado (SQL direto como sig_app)")
    void triggerBarraAtalho() {
        UUID id = abrirAditivo(TENANT_A, "2026/0004");

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update(
                "UPDATE processo SET status_atual = 'ASSINADO', acao_pendente = 'ASSINAR' WHERE id = ?", id)))
                .hasStackTraceContaining("Tramitacao recusada: ELABORACAO --(ASSINAR)--> ASSINADO nao existe no fluxo do tipo ADITIVO");   // o PostgreSQL prefixa "ERROR:" e acrescenta "Onde:"

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update(
                "UPDATE processo SET status_atual = 'PARECER_JURIDICO', acao_pendente = NULL WHERE id = ?", id)))
                .hasMessageContaining("sem uma acao informada");

        assertThat(comoTenant(TENANT_A, () -> processos.findById(id).orElseThrow().getStatusAtual()))
                .isEqualTo("ELABORACAO");
    }

    @Test
    @DisplayName("historico imutavel: sig_app nao atualiza, nao apaga e nao forja movimentacao")
    void historicoImutavel() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0005");
        comoTenant(TENANT_A, () -> service.tramitar(id, "ENVIAR"));

        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                jdbc.update("UPDATE processo_movimentacao SET acao = 'FORJADA'"))).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () ->
                jdbc.update("DELETE FROM processo_movimentacao"))).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update(
                "INSERT INTO processo_movimentacao (tenant_id, processo_id, de_status, para_status, acao, "
                        + "mesa_anterior, mesa_nova, tempo_na_mesa) SELECT tenant_id, id, 'A', 'B', 'FORJA', 'x', 'y', "
                        + "interval '0' FROM processo")))
                .isInstanceOf(DataAccessException.class);
        assertThat(comoTenant(TENANT_A, () -> service.historico(id))).hasSize(1);
    }

    @Test
    @DisplayName("isolamento: o outro municipio nao ve nem tramita o processo (404)")
    void isolamento() {
        logarComo("GESTOR_CONTRATO", "ADMIN_LOCAL");
        UUID id = abrirAditivo(TENANT_A, "2026/0006");

        assertThatThrownBy(() -> comoTenant(TENANT_B, () -> service.tramitar(id, "ENVIAR")))
                .isInstanceOf(RecursoNaoEncontradoException.class);
        assertThatThrownBy(() -> comoTenant(TENANT_B, () -> service.historico(id)))
                .isInstanceOf(RecursoNaoEncontradoException.class);
    }

    @Test
    @DisplayName("fluxo proprio do municipio sobrescreve o padrao so para o tipo; o outro municipio segue no padrao")
    void fluxoProprioSobrescreve() {
        logarComo("GESTOR_CONTRATO");
        adminJdbc().update("INSERT INTO fluxo_transicao (tenant_id, tipo, status_atual, acao, proximo_status, mesa_destino) "
                + "VALUES (?, 'ADITIVO', 'ELABORACAO', 'ENVIAR', 'AGUARDANDO_ASSINATURA', 'GABINETE')", TENANT_A);
        UUID a = abrirAditivo(TENANT_A, "2026/0007");
        UUID b = abrirAditivo(TENANT_B, "2026/0008");

        assertThat(comoTenant(TENANT_A, () -> service.tramitar(a, "ENVIAR")).getStatusAtual())
                .isEqualTo("AGUARDANDO_ASSINATURA");   // fluxo do municipio A
        assertThat(comoTenant(TENANT_B, () -> service.tramitar(b, "ENVIAR")).getStatusAtual())
                .isEqualTo("PARECER_JURIDICO");        // B continua no padrao do SIG
    }

    @Test
    @DisplayName("a aplicacao nao edita o fluxo padrao (tenant NULL) e a aresta exata nao duplica")
    void fluxoPadraoProtegido() {
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update(
                "INSERT INTO fluxo_transicao (tenant_id, tipo, status_atual, acao, proximo_status) "
                        + "VALUES (NULL, 'ADITIVO', 'X', 'Y', 'Z')"))).isInstanceOf(DataAccessException.class);
        // a aresta do padrao ja existe: repetir (tenant NULL) viola UNIQUE NULLS NOT DISTINCT, mesmo como dono
        assertThatThrownBy(() -> adminJdbc().update("INSERT INTO fluxo_transicao (tenant_id, tipo, status_atual, acao, proximo_status) "
                + "VALUES (NULL, 'ADITIVO', 'ELABORACAO', 'ENVIAR', 'PARECER_JURIDICO')"))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    @DisplayName("listagem: so os processos do municipio, paginada e filtrada por tipo e status")
    void listagemIsolaPorTenantEFiltra() {
        logarComo("GESTOR_CONTRATO");
        abrirAditivo(TENANT_A, "2026/7101");
        abrirAditivo(TENANT_A, "2026/7102");
        abrirAditivo(TENANT_B, "2026/7901");

        PaginaResponse<ProcessoDto.Resumo> todos = comoTenant(TENANT_A,
                () -> service.listar(null, null, PageRequest.of(0, 20)));
        assertThat(todos.conteudo()).extracting(ProcessoDto.Resumo::numero)
                .contains("2026/7101", "2026/7102")
                .doesNotContain("2026/7901");

        PaginaResponse<ProcessoDto.Resumo> porTipo = comoTenant(TENANT_A,
                () -> service.listar("ADITIVO", "ELABORACAO", PageRequest.of(0, 20)));
        assertThat(porTipo.conteudo()).extracting(ProcessoDto.Resumo::numero).contains("2026/7101", "2026/7102");
        assertThat(porTipo.conteudo()).allMatch(r -> r.tipo().equals("ADITIVO") && r.statusAtual().equals("ELABORACAO"));

        PaginaResponse<ProcessoDto.Resumo> outroTipo = comoTenant(TENANT_A,
                () -> service.listar("CONTRATO", null, PageRequest.of(0, 20)));
        assertThat(outroTipo.total()).isZero();
    }
}
