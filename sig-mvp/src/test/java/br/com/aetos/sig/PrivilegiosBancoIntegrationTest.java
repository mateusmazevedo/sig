package br.com.aetos.sig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Privilegios do sig_app (V12) como contrato: o que deve ser negado e o que deve continuar permitido.
 *
 * Roda como sig_app (o jdbc da base), sem superusuario nem BYPASSRLS, entao o GRANT e quem decide.
 * Usa "WHERE false": o privilegio e checado antes de qualquer linha, e nada e alterado de fato.
 */
class PrivilegiosBancoIntegrationTest extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    /** Tabelas do nucleo onde a aplicacao nunca apaga linhas (ver docs/privilegios-banco.md). */
    private static final List<String> SEM_DELETE_FISICO = List.of(
            "tenant", "perfil", "usuario", "contrato", "aditivo_contrato", "comprovante_terceirizada",
            "folha_mensal_resumo", "lrf_apuracao_mensal", "processo", "processo_movimentacao",
            "fluxo_transicao", "assinatura_lote", "assinatura", "escalonamento_politica",
            "escalonamento_disparo", "evento_outbox");

    @Test
    @DisplayName("sig_app nao apaga fisicamente nenhuma tabela do nucleo")
    void semDeleteFisicoNoNucleo() {
        for (String tabela : SEM_DELETE_FISICO) {
            assertThatThrownBy(() -> comoTenantVoid(TENANT_A,
                    () -> jdbc.update("DELETE FROM " + tabela + " WHERE false")))
                    .as("DELETE em %s", tabela)
                    .hasStackTraceContaining("permission denied");
        }
    }

    @Test
    @DisplayName("sig_app continua apagando o vinculo usuario-perfil (orphanRemoval do Usuario)")
    void deleteDeUsuarioPerfilEPermitido() {
        assertThatCode(() -> comoTenantVoid(TENANT_A,
                () -> jdbc.update("DELETE FROM usuario_perfil WHERE false")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("historico (processo_movimentacao) e so leitura para o sig_app")
    void historicoESoLeitura() {
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A,
                () -> jdbc.update("UPDATE processo_movimentacao SET acao = acao WHERE false")))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> comoTenantVoid(TENANT_A,
                () -> jdbc.update("INSERT INTO processo_movimentacao (tenant_id) SELECT tenant_id FROM processo WHERE false")))
                .hasStackTraceContaining("permission denied");
    }

    @Test
    @DisplayName("tenant (V13): a aplicacao nao cria nem altera municipio")
    void tenantNaoECriadoNemAlteradoPelaApp() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO tenant (nome) SELECT nome FROM tenant WHERE false"))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> jdbc.update("UPDATE tenant SET ativo = ativo WHERE false"))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM tenant WHERE false"))
                .hasStackTraceContaining("permission denied");
    }

    @Test
    @DisplayName("tenant (V13): resolucao por subdominio e parametros da LRF continuam lendo")
    void tenantLeOsCamposQueAAplicacaoUsa() {
        assertThatCode(() -> jdbc.queryForList(
                "SELECT id, nome, subdominio, ativo, config, lrf_limite_pessoal_pct, lrf_alerta_pct, "
                        + "lrf_prudencial_pct, aditivo_limite_geral_pct, aditivo_limite_reforma_pct, modo_bloqueio_pagamento "
                        + "FROM tenant WHERE false"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("tenant (V13): dados que a aplicacao nao usa (CNPJ, IBGE, UF, auditoria) ficam fora do alcance")
    void tenantNaoExpoeCamposAlemDoNecessario() {
        for (String coluna : List.of("cnpj", "codigo_ibge", "uf", "created_at", "updated_by", "version")) {
            assertThatThrownBy(() -> jdbc.queryForList("SELECT " + coluna + " FROM tenant WHERE false"))
                    .as("SELECT %s", coluna)
                    .hasStackTraceContaining("permission denied");
        }
    }

    @Test
    @DisplayName("evento_outbox: o estado de entrega pode ser atualizado")
    void outboxPermiteAtualizarEstadoDeEntrega() {
        assertThatCode(() -> comoTenantVoid(TENANT_A,
                () -> jdbc.update("UPDATE evento_outbox SET tentativas = tentativas WHERE false")))
                .doesNotThrowAnyException();
    }
}
