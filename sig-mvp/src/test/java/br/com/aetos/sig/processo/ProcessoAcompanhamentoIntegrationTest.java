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
class ProcessoAcompanhamentoIntegrationTest extends IntegrationTestBase {

    @Autowired
    ProcessoService service;
    @Autowired
    ProcessoAcompanhamentoService acomp;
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
    @DisplayName("acompanhar: liga, aparece em meus acompanhados, desliga; so o proprio usuario ve")
    void acompanhar() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0201");

        comoTenant(TENANT_A, () -> { acomp.acompanhar(id, true); return null; });
        assertThat(comoTenant(TENANT_A, () -> acomp.estaAcompanhando(id))).isTrue();
        assertThat(comoTenant(TENANT_A, () -> acomp.meusAcompanhados())).extracting(x -> x.id()).containsExactly(id);

        logarComo("GESTOR_CONTRATO");   // outro usuario (subject novo)
        assertThat(comoTenant(TENANT_A, () -> acomp.meusAcompanhados())).isEmpty();

        logarComo("GESTOR_CONTRATO");
        comoTenant(TENANT_A, () -> { acomp.acompanhar(id, false); return null; });
        assertThat(comoTenant(TENANT_A, () -> acomp.estaAcompanhando(id))).isFalse();
    }

    @Test
    @DisplayName("anotacao: grava com autor, lista em ordem; vazia e longa sao recusadas")
    void anotacoes() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0202");

        comoTenant(TENANT_A, () -> acomp.anotar(id, "Falta a planilha de medição"));
        comoTenant(TENANT_A, () -> acomp.anotar(id, "Cobrado por telefone"));

        var lista = comoTenant(TENANT_A, () -> acomp.anotacoes(id));
        assertThat(lista).extracting(x -> x.texto()).containsExactly("Falta a planilha de medição", "Cobrado por telefone");
        assertThat(lista.get(0).autorEmail()).isEqualTo("gestor@teste");
        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> acomp.anotar(id, "   ")))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("Escreva");
        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> acomp.anotar(id, "x".repeat(1001))))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("1000");
    }

    @Test
    @DisplayName("GUARDA NO BANCO: anotacao nao muda nem apaga (sig_app sem UPDATE/DELETE, e trigger append-only)")
    void anotacaoImutavel() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0203");
        comoTenant(TENANT_A, () -> acomp.anotar(id, "Texto original"));

        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> {
            jdbc.update("UPDATE processo_anotacao SET texto = 'adulterado' WHERE processo_id = ?", id);
            return null;
        })).isInstanceOf(DataAccessException.class).satisfies(e -> assertThat(recusadoPeloBanco(e)).isTrue());
        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> {
            jdbc.update("DELETE FROM processo_anotacao WHERE processo_id = ?", id);
            return null;
        })).isInstanceOf(DataAccessException.class).satisfies(e -> assertThat(recusadoPeloBanco(e)).isTrue());
    }

    /** Recusa por privilegio (sig_app nao tem UPDATE/DELETE) ou pelo trigger append-only: qualquer uma vale. */
    private static boolean recusadoPeloBanco(Throwable e) {
        String pilha = org.apache.commons.lang3.exception.ExceptionUtils.getStackTrace(e);
        return pilha.contains("permission denied") || pilha.contains("append-only");
    }

    @Test
    @DisplayName("isolamento: outro municipio nao acompanha, nao le e nao anota processo daqui")
    void isolamento() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0204");
        comoTenant(TENANT_A, () -> acomp.anotar(id, "Sigiloso do A"));

        assertThatThrownBy(() -> comoTenant(TENANT_B, () -> { acomp.acompanhar(id, true); return null; }))
                .isInstanceOf(RecursoNaoEncontradoException.class);
        assertThatThrownBy(() -> comoTenant(TENANT_B, () -> acomp.anotacoes(id)))
                .isInstanceOf(RecursoNaoEncontradoException.class);
        assertThatThrownBy(() -> comoTenant(TENANT_B, () -> acomp.anotar(id, "Intruso")))
                .isInstanceOf(RecursoNaoEncontradoException.class);
    }

    @Test
    @DisplayName("alertas: processo com prazo aparece no grupo da sua mesa; dias fora da faixa recusados")
    void alertasDePrazo() {
        logarComo("GESTOR_CONTRATO");
        UUID id = abrirAditivo(TENANT_A, "2026/0205");
        Processo p = comoTenant(TENANT_A, () -> service.tramitar(id, "ENVIAR"));   // SLA VIP de 24 h na mesa nova

        var grupos = comoTenant(TENANT_A, () -> acomp.alertasDePrazo(3));
        assertThat(grupos).extracting(g -> g.mesa()).contains(p.getMesaAtual());
        var grupo = grupos.stream().filter(g -> g.mesa().equals(p.getMesaAtual())).findFirst().orElseThrow();
        assertThat(grupo.processos()).extracting(x -> x.numero()).contains("2026/0205");

        assertThatThrownBy(() -> comoTenant(TENANT_A, () -> acomp.alertasDePrazo(-1)))
                .isInstanceOf(RegraNegocioException.class);
    }
}
