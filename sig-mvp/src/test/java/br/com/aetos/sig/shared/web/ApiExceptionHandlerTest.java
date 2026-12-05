package br.com.aetos.sig.shared.web;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ProblemDetail;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/** Sem Spring e sem Docker: so a traducao de erros do banco para HTTP. */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void triggerDeLimiteDeAditivoViraUnprocessableEntityComMensagemDeNegocio() {
        var sql = new SQLException(
                "ERROR: Aditivo excede o limite de acrescimo de 25.00 % do valor inicial (Lei 14.133/21, art. 125)\n"
                        + "  Where: PL/pgSQL function fn_aditivo_aplicar() line 22 at RAISE", "23514");

        ProblemDetail pd = handler.integridade(new DataIntegrityViolationException("could not execute statement", sql));

        assertThat(pd.getStatus()).isEqualTo(422);
        assertThat(pd.getDetail()).contains("limite de acrescimo").contains("art. 125");
        assertThat(pd.getDetail()).doesNotContain("PL/pgSQL");   // nao vaza detalhe interno do banco
        assertThat(pd.getProperties()).containsEntry("codigo", "REGRA_VIOLADA_NO_BANCO");
    }

    @Test
    void checkConstraintGenericaNaoExpoeNomeDeTabelaNemConstraint() {
        var sql = new SQLException(
                "ERROR: new row for relation \"contrato\" violates check constraint \"ck_contrato_limite_acr\"", "23514");

        ProblemDetail pd = handler.integridade(new DataIntegrityViolationException("x", sql));

        assertThat(pd.getStatus()).isEqualTo(422);
        assertThat(pd.getDetail()).doesNotContain("contrato").doesNotContain("ck_");
    }

    @Test
    void violacaoDeUnicidadeViraConflict() {
        var sql = new SQLException("ERROR: duplicate key value violates unique constraint \"uq_contrato_numero\"", "23505");

        ProblemDetail pd = handler.integridade(new DataIntegrityViolationException("x", sql));

        assertThat(pd.getStatus()).isEqualTo(409);
        assertThat(pd.getProperties()).containsEntry("codigo", "REGISTRO_DUPLICADO");
    }
}
