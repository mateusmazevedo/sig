package br.com.aetos.sig;

import br.com.aetos.sig.shared.tenant.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Base dos testes de integracao: PostgreSQL 16 real em contêiner (um por JVM, compartilhado
 * entre as classes de teste).
 *
 * Dois usuarios, como em producao:
 *  - sig_owner (superusuario do contêiner): so o Flyway e a limpeza dos testes o usam;
 *  - sig_app   (sem superuser, sem BYPASSRLS): o da aplicacao. Superusuario IGNORA o RLS,
 *    entao testar com ele daria um falso verde.
 */
// MOCK (e nao NONE): o SecurityConfig exige HttpSecurity, que so existe com ambiente web. Sem isso,
// toda subclasse sem @SpringBootTest proprio falha ao montar o contexto.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = "sig.anti-gaveta.ativo=false")   // o scanner so roda nos testes que o pedem: nada de cobranca em paralelo
public abstract class IntegrationTestBase {

    protected static final UUID TENANT_A = UUID.fromString("a0000000-0000-4000-8000-000000000001");
    protected static final UUID TENANT_B = UUID.fromString("b0000000-0000-4000-8000-000000000002");

    private static final String OWNER = "sig_owner";
    private static final String APP_USER = "sig_app";
    private static final String APP_PASSWORD = "sig_app_pwd";

    public static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("sig")
            .withUsername(OWNER)
            .withPassword("sig_owner_pwd");

    static {
        POSTGRES.start();
        criarPapelDaAplicacao();
    }

    private static void criarPapelDaAplicacao() {
        try (Connection con = DriverManager.getConnection(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             Statement st = con.createStatement()) {
            st.execute("CREATE ROLE " + APP_USER + " LOGIN PASSWORD '" + APP_PASSWORD
                    + "' NOSUPERUSER NOBYPASSRLS");
            st.execute("GRANT USAGE ON SCHEMA public TO " + APP_USER);
            // SEM "ALTER DEFAULT PRIVILEGES": os privilegios do sig_app vem so da V12 (explicita).
            // Assim os testes validam a migracao de verdade; uma tabela nova sem grant quebra aqui, como em producao.
        } catch (SQLException e) {
            throw new IllegalStateException("Falha ao preparar o papel da aplicacao", e);
        }
    }

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_USER);
        registry.add("spring.datasource.password", () -> APP_PASSWORD);
        // Um unico slot no pool: forca a reutilizacao da conexao entre transacoes e prova
        // que o tenant de uma transacao nao vaza para a seguinte. Timeout curto: se algum
        // codigo pedir 2 conexoes, o teste falha rapido em vez de travar.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "1");
        registry.add("spring.datasource.hikari.connection-timeout", () -> "5000");
        // JWT proprio do SIG; BCrypt barato nos testes (em producao o padrao e 12)
        registry.add("sig.jwt.secret", () -> "segredo-de-teste-para-integracao-com-mais-de-32-bytes");
        registry.add("sig.seguranca.bcrypt-strength", () -> "4");
        // Flyway migra como dono do esquema
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        // V4 (municipios de teste) desligada: os testes criam os proprios municipios (rosario, saoluis)
        registry.add("spring.flyway.placeholders.dados_teste", () -> "false");
    }

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private PasswordEncoder passwordEncoder;

    /**
     * Cria um usuario ja com BCrypt e os perfis pedidos (via superusuario: ignora o RLS, como um
     * script de carga). Os 7 perfis de cada municipio sao criados pelo banco quando o tenant nasce.
     */
    protected UUID criarUsuario(UUID tenantId, String email, String senha, String cnpj, String... perfis) {
        JdbcTemplate admin = admin();
        UUID id = UUID.randomUUID();
        admin.update("INSERT INTO usuario (id, tenant_id, email, nome, senha_hash, fornecedor_cnpj) VALUES (?,?,?,?,?,?)",
                id, tenantId, email.toLowerCase(), "Usuario " + email, passwordEncoder.encode(senha), cnpj);
        for (String perfil : perfis) {
            admin.update("""
                    INSERT INTO usuario_perfil (tenant_id, usuario_id, perfil_id)
                    SELECT ?, ?, id FROM perfil WHERE tenant_id = ? AND codigo = ?
                    """, tenantId, id, tenantId, perfil);
        }
        return id;
    }

    protected JdbcTemplate adminJdbc() {
        return admin();
    }

    private static JdbcTemplate admin() {
        return new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
    }

    @BeforeEach
    void resetarBanco() {
        TenantContext.clear();
        JdbcTemplate admin = admin();   // superusuario: TRUNCATE ignora RLS
        admin.execute("TRUNCATE processo_movimentacao, processo, fluxo_transicao, usuario_perfil, usuario, perfil, aditivo_contrato, comprovante_terceirizada, "
                + "contrato, folha_mensal_resumo, lrf_apuracao_mensal, tenant CASCADE");
        admin.execute("SELECT fn_semear_fluxo_padrao()");   // o TRUNCATE ... CASCADE levou o fluxo padrao junto
        admin.update("INSERT INTO tenant (id, nome, cnpj, uf, subdominio) VALUES (?, ?, ?, ?, ?)",
                TENANT_A, "Prefeitura de Rosario", "11111111000111", "MA", "rosario");
        admin.update("INSERT INTO tenant (id, nome, cnpj, uf, subdominio) VALUES (?, ?, ?, ?, ?)",
                TENANT_B, "Prefeitura de Sao Luis", "22222222000122", "MA", "saoluis");
    }

    @AfterEach
    void limparContexto() {
        TenantContext.clear();
    }

    /** Executa a acao numa transacao NOVA autenticada como o tenant (o que o TenantFilter faz). */
    protected <T> T comoTenant(UUID tenantId, Supplier<T> acao) {
        Optional<UUID> anterior = TenantContext.current();
        TenantContext.set(tenantId);
        try {
            return new TransactionTemplate(transactionManager).execute(status -> acao.get());
        } finally {
            anterior.ifPresentOrElse(TenantContext::set, TenantContext::clear);
        }
    }

    protected void comoTenantVoid(UUID tenantId, Runnable acao) {
        comoTenant(tenantId, () -> {
            acao.run();
            return null;
        });
    }

    /** Transacao sem nenhum tenant no contexto (requisicao nao autenticada ou job sem contexto). */
    protected <T> T semTenant(Supplier<T> acao) {
        TenantContext.clear();
        return new TransactionTemplate(transactionManager).execute(status -> acao.get());
    }
}
