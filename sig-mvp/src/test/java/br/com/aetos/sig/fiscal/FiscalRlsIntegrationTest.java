package br.com.aetos.sig.fiscal;

import br.com.aetos.sig.IntegrationTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V14 no banco: isolamento por municipio (RLS FORCE + policy) e privilegios do sig_app nas 7 tabelas fiscais.
 * Le como sig_app (o jdbc da base) sem filtro nenhum por tenant_id: quem separa os municipios e so o RLS.
 */
class FiscalRlsIntegrationTest extends IntegrationTestBase {

    private static final LocalDate COMP = LocalDate.of(2026, 11, 1);

    @Autowired
    private JdbcTemplate jdbc;

    private void semearOsDoisMunicipios() {
        FiscalTestDados.semear(adminJdbc(), TENANT_A, COMP, 100);
        FiscalTestDados.semear(adminJdbc(), TENANT_B, COMP, 999);
    }

    @Test
    @DisplayName("RLS esta ligado e FORCADO, com a policy tenant_isolation, em todas as tabelas fiscais")
    void rlsLigadoEForcado() {
        for (String tabela : FiscalTestDados.TABELAS) {
            var estado = adminJdbc().queryForMap(
                    "SELECT relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname = ?", tabela);
            assertThat(estado.get("relrowsecurity")).as("ENABLE RLS em %s", tabela).isEqualTo(true);
            assertThat(estado.get("relforcerowsecurity")).as("FORCE RLS em %s", tabela).isEqualTo(true);
            Integer politicas = adminJdbc().queryForObject(
                    "SELECT count(*) FROM pg_policies WHERE tablename = ? AND policyname = 'tenant_isolation'",
                    Integer.class, tabela);
            assertThat(politicas).as("policy em %s", tabela).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("cada municipio enxerga somente as proprias linhas, em todas as tabelas")
    void cadaMunicipioVeSoOQueEDele() {
        semearOsDoisMunicipios();
        for (String tabela : FiscalTestDados.TABELAS) {
            String sql = "SELECT count(*) FROM " + tabela;       // sem WHERE tenant_id: so o RLS filtra
            assertThat(comoTenant(TENANT_A, () -> jdbc.queryForObject(sql, Integer.class)))
                    .as("%s visto por A", tabela).isEqualTo(1);
            assertThat(comoTenant(TENANT_B, () -> jdbc.queryForObject(sql, Integer.class)))
                    .as("%s visto por B", tabela).isEqualTo(1);
            assertThat(comoTenant(TENANT_A, () -> jdbc.queryForObject(
                    "SELECT count(*) FROM " + tabela + " WHERE tenant_id = ?", Integer.class, TENANT_B)))
                    .as("%s: A pedindo o tenant_id de B", tabela).isZero();
        }
    }

    @Test
    @DisplayName("sem tenant na sessao nenhuma linha e visivel (falha fechada)")
    void semTenantNaoVeNada() {
        semearOsDoisMunicipios();
        for (String tabela : FiscalTestDados.TABELAS) {
            assertThat(semTenant(() -> jdbc.queryForObject("SELECT count(*) FROM " + tabela, Integer.class)))
                    .as("%s sem tenant", tabela).isZero();
        }
    }

    @Test
    @DisplayName("o valor lido e o do proprio municipio, nao o do vizinho")
    void valoresNaoSeMisturam() {
        semearOsDoisMunicipios();
        assertThat(comoTenant(TENANT_A, () -> jdbc.queryForObject(
                "SELECT arrecadado_mes FROM fiscal_receita_fonte", java.math.BigDecimal.class)))
                .isEqualByComparingTo("100");
        assertThat(comoTenant(TENANT_B, () -> jdbc.queryForObject(
                "SELECT arrecadado_mes FROM fiscal_receita_fonte", java.math.BigDecimal.class)))
                .isEqualByComparingTo("999");
    }

    /** Tabelas que a carga por planilha grava (V15/V16): INSERT e UPDATE liberados; as demais seguem so de leitura. */
    private static final java.util.Set<String> GRAVADAS_PELA_CARGA =
            java.util.Set.of("fiscal_receita_fonte", "fiscal_execucao_secretaria", "fiscal_folha_secretaria",
                    "fiscal_caixa_saldo", "fiscal_caixa_obrigacao", "fiscal_minimo_constitucional");

    @Test
    @DisplayName("sig_app: DELETE e TRUNCATE negados em todas as tabelas fiscais; INSERT/UPDATE so nas tres da carga")
    void aplicacaoSoLe() {
        for (String tabela : FiscalTestDados.TABELAS) {
            assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.update("DELETE FROM " + tabela + " WHERE false")))
                    .as("DELETE em %s", tabela).hasStackTraceContaining("permission denied");
            assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.execute("TRUNCATE " + tabela)))
                    .as("TRUNCATE em %s", tabela).hasStackTraceContaining("permission denied");
            if (GRAVADAS_PELA_CARGA.contains(tabela)) {
                continue;
            }
            assertThat(comoTenant(TENANT_A, () -> jdbc.queryForObject("SELECT count(*) FROM " + tabela, Integer.class)))
                    .as("SELECT em %s", tabela).isNotNull();
            assertThatThrownBy(() -> comoTenantVoid(TENANT_A,
                    () -> jdbc.update("INSERT INTO " + tabela + " (tenant_id) VALUES (?)", TENANT_A)))
                    .as("INSERT em %s", tabela).hasStackTraceContaining("permission denied");
            assertThatThrownBy(() -> comoTenantVoid(TENANT_A,
                    () -> jdbc.update("UPDATE " + tabela + " SET competencia = competencia WHERE false")))
                    .as("UPDATE em %s", tabela).hasStackTraceContaining("permission denied");
            assertThatThrownBy(() -> comoTenantVoid(TENANT_A,
                    () -> jdbc.update("DELETE FROM " + tabela + " WHERE false")))
                    .as("DELETE em %s", tabela).hasStackTraceContaining("permission denied");
            assertThatThrownBy(() -> comoTenantVoid(TENANT_A, () -> jdbc.execute("TRUNCATE " + tabela)))
                    .as("TRUNCATE em %s", tabela).hasStackTraceContaining("permission denied");
        }
    }

    @Test
    @DisplayName("restricao de dominio: estagios da despesa e competencia no dia 1")
    void restricoesDeDominio() {
        assertThatThrownBy(() -> adminJdbc().update("""
                INSERT INTO fiscal_execucao_secretaria (tenant_id, competencia, secretaria_id, dotacao_atualizada, empenhado, liquidado, pago)
                VALUES (?, ?, ?, 100, 50, 60, 10)""", TENANT_A, COMP, FiscalTestDados.secretaria(adminJdbc(), TENANT_A, "X", "X")))      // liquidado > empenhado
                .hasStackTraceContaining("ck_fiscal_execucao_estagios");
        assertThatThrownBy(() -> adminJdbc().update(
                "INSERT INTO fiscal_caixa_obrigacao (tenant_id, competencia, obrigacoes_a_pagar) VALUES (?, ?, 1)",
                TENANT_A, LocalDate.of(2026, 11, 15)))
                .hasStackTraceContaining("ck_fiscal_caixa_obrigacao_comp");
    }
}
