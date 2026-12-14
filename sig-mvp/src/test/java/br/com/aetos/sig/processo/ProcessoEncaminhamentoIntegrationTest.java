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
class ProcessoEncaminhamentoIntegrationTest extends IntegrationTestBase {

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
    @DisplayName("encaminhar: muda so a mesa (status fica), grava historico ENCAMINHAR com motivo e prazo")
    void encaminhaSoAMesa() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0101");

        Processo p = comoTenant(TENANT_A, () -> service.encaminhar(id, "PROCURADORIA", 3, "Precisa de parecer antes do aditivo"));

        assertThat(p.getMesaAtual()).isEqualTo("PROCURADORIA");
        assertThat(p.getStatusAtual()).as("o status nao muda num encaminhamento").isEqualTo("ELABORACAO");
        assertThat(p.getPrazoFinal()).isNotNull();
        List<ProcessoMovimentacao> hist = comoTenant(TENANT_A, () -> service.historico(id));
        assertThat(hist).hasSize(1);
        assertThat(hist.get(0).getAcao()).isEqualTo("ENCAMINHAR");
        assertThat(hist.get(0).getMesaAnterior()).isEqualTo("GESTAO_CONTRATOS");
        assertThat(hist.get(0).getMesaNova()).isEqualTo("PROCURADORIA");
        assertThat(hist.get(0).getMotivo()).isEqualTo("Precisa de parecer antes do aditivo");
        assertThat(hist.get(0).getAtorUsuarioId()).isNotNull();
    }

    @Test
    @DisplayName("tramitacao de status depois do encaminhamento continua valendo pelo fluxo")
    void statusDepoisDoEncaminhamento() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0102");
        comoTenant(TENANT_A, () -> service.encaminhar(id, "PROCURADORIA", null, "Encaminhado para análise jurídica"));

        Processo p = comoTenant(TENANT_A, () -> service.tramitar(id, "ENVIAR"));

        assertThat(p.getStatusAtual()).isEqualTo("PARECER_JURIDICO");
        assertThat(p.getMesaAtual()).as("a mesa agora vem do fluxo, nao do encaminhamento").isEqualTo("PROCURADORIA");
    }

    @Test
    @DisplayName("devolver = encaminhar de volta a mesa anterior, com historico")
    void devolverVoltaAMesa() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0103");
        comoTenant(TENANT_A, () -> service.encaminhar(id, "PROCURADORIA", null, "Ida para análise"));

        Processo p = comoTenant(TENANT_A, () -> service.encaminhar(id, "GESTAO_CONTRATOS", null, "Devolvido para ajuste"));

        assertThat(p.getMesaAtual()).isEqualTo("GESTAO_CONTRATOS");
        assertThat(comoTenant(TENANT_A, () -> service.historico(id))).hasSize(2);
    }

    @Test
    @DisplayName("mesa fora do fluxo, mesma mesa, motivo curto e prazo invalido sao recusados com codigo")
    void validacoes() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0104");

        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> service.encaminhar(id, "MESA_INVENTADA", null, "Motivo suficiente")))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("não é mesa prevista");
        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> service.encaminhar(id, "GESTAO_CONTRATOS", null, "Motivo suficiente")))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("já está nesta mesa");
        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> service.encaminhar(id, "PROCURADORIA", null, "oi")))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("mínimo 5");
        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> service.encaminhar(id, "PROCURADORIA", 0, "Motivo suficiente")))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("prazo");
    }

    @Test
    @DisplayName("papel sem permissao (FISCAL) nao encaminha")
    void semPapel() {
        logarComo("FISCAL");
        UUID id = abrirAditivo(TENANT_A, "2026/0105");

        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> service.encaminhar(id, "PROCURADORIA", null, "Motivo suficiente")))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }

    @Test
    @DisplayName("GUARDA NO BANCO: trocar a mesa por UPDATE direto, sem encaminhamento autorizado, e recusado")
    void bancoRecusaMesaSemAutorizacao() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0106");

        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> {
            jdbc.update("UPDATE processo SET mesa_atual = 'PROCURADORIA' WHERE id = ?", id);
            return null;
        })).isInstanceOf(DataAccessException.class)
                .hasStackTraceContaining("so muda por encaminhamento autorizado");
    }

    @Test
    @DisplayName("isolamento: outro municipio nao encaminha processo daqui")
    void isolamento() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0107");

        assertThatThrownBy(() -> comoTenant(TENANT_B, () -> service.encaminhar(id, "PROCURADORIA", null, "Motivo suficiente")))
                .isInstanceOf(RecursoNaoEncontradoException.class);
    }
}
