package br.com.aetos.sig.shared.tenant;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Liga o Row-Level Security ao tenant da requisicao.
 *
 * Logo depois de abrir cada transacao, executa na MESMA conexao:
 *     SELECT set_config('app.tenant_id', '<uuid>', true)
 * O terceiro argumento (is_local = true) limita o valor a transacao: no commit ou rollback
 * o PostgreSQL o descarta, entao a conexao volta ao pool sem tenant (seguro tambem com
 * PgBouncer em modo transaction). Sem tenant no contexto, grava '' e as politicas RLS
 * (NULLIF(..., '')::uuid) nao enxergam nenhuma linha: falha fechada.
 *
 * Por que aqui e nao em StatementInspector ou AOP: o inspector so reescreve o texto de uma
 * instrucao e nao consegue executar outro comando antes dela; um aspecto em @Transactional
 * depende da ordem dos advices e nao cobre TransactionTemplate. O gerenciador de transacao
 * cobre todos os caminhos (@Transactional, repositorios Spring Data, TransactionTemplate).
 */
public class TenantAwareJpaTransactionManager extends JpaTransactionManager {

    private static final String SQL = "SELECT set_config('app.tenant_id', ?, true)";

    public TenantAwareJpaTransactionManager(EntityManagerFactory emf) {
        super(emf);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);

        DataSource dataSource = getDataSource();
        if (dataSource == null) {
            abortar(transaction);
            throw new CannotCreateTransactionException(
                    "DataSource nao detectado: nao e possivel aplicar o tenant no banco");
        }
        Connection con = DataSourceUtils.getConnection(dataSource); // a conexao da transacao em curso
        try (PreparedStatement ps = con.prepareStatement(SQL)) {
            ps.setString(1, TenantContext.current().map(UUID::toString).orElse(""));
            ps.execute();
        } catch (SQLException e) {
            abortar(transaction);
            throw new CannotCreateTransactionException("Falha ao definir app.tenant_id no banco", e);
        } finally {
            DataSourceUtils.releaseConnection(con, dataSource);
        }
    }

    private void abortar(Object transaction) {
        try {
            doCleanupAfterCompletion(transaction);
        } catch (RuntimeException ignorada) {
            // a excecao original e a que importa
        }
    }
}
