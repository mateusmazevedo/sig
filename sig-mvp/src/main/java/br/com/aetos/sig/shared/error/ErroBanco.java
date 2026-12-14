package br.com.aetos.sig.shared.error;

import org.springframework.dao.DataAccessException;

import java.sql.SQLException;

/**
 * Traduz a violacao de regra que um trigger do banco levantou (ERRCODE check_violation, SQLSTATE 23514)
 * na mensagem de negocio do trigger. Outros erros de banco seguem como estao.
 */
public final class ErroBanco {

    private static final String CHECK_VIOLATION = "23514";

    private ErroBanco() {}

    public static RegraNegocioException se(DataAccessException e, String codigo) {
        Throwable causa = e;
        while (causa != null) {
            if (causa instanceof SQLException sql && CHECK_VIOLATION.equals(sql.getSQLState())) {
                String msg = sql.getMessage() == null ? "Operacao recusada pelo banco" : sql.getMessage().lines().findFirst().orElse("");
                return RegraNegocioException.of(codigo, msg.replaceFirst("^ERROR:\\s*", "").trim());
            }
            causa = causa.getCause();
        }
        throw e;
    }
}
