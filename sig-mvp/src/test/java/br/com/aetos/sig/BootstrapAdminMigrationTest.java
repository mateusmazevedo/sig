package br.com.aetos.sig;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Roda V1 + V2 + V3 num banco NOVO (as migracoes reais, como na primeira subida de um ambiente) e confere o
 * bootstrap. Nao usa o banco compartilhado dos outros testes porque eles apagam os dados a cada teste.
 * Resolve o hash exatamente como o Spring faz com o application.yml (placeholder + padrao).
 */
class BootstrapAdminMigrationTest {

    private static final String BASE = "sig_bootstrap";

    private String urlDaBase;

    @BeforeEach
    void criarBaseLimpa() throws Exception {
        var pg = IntegrationTestBase.POSTGRES;
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
             Statement s = c.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS " + BASE + " WITH (FORCE)");
            s.execute("CREATE DATABASE " + BASE);
        }
        urlDaBase = pg.getJdbcUrl().replaceFirst("/" + pg.getDatabaseName() + "(\\?|$)", "/" + BASE + "$1");
    }

    @AfterEach
    void removerBase() throws Exception {
        var pg = IntegrationTestBase.POSTGRES;
        try (Connection c = DriverManager.getConnection(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword());
             Statement s = c.createStatement()) {
            s.execute("DROP DATABASE IF EXISTS " + BASE + " WITH (FORCE)");
        }
    }

    /** O valor que o Flyway receberia na subida real: o resolvido a partir do application.yml. */
    private static String hashDoApplicationYml() throws Exception {
        return BootstrapHashTest.hashDoApplicationYml();
    }

    @Test
    @DisplayName("V3: cria o municipio raiz e o master com TODOS os perfis e senha 123456 (troca obrigatoria)")
    void bootstrapDoMaster() throws Exception {
        String hash = hashDoApplicationYml();
        var pg = IntegrationTestBase.POSTGRES;

        Flyway.configure()
                .dataSource(urlDaBase, pg.getUsername(), pg.getPassword())
                .locations("classpath:db/migration")
                .placeholders(Map.of("bootstrap_senha_hash", hash, "dados_teste", "false"))
                .load()
                .migrate();

        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(urlDaBase, pg.getUsername(), pg.getPassword()));

        Map<String, Object> tenant = jdbc.queryForMap("SELECT id, nome, subdominio, ativo FROM tenant");
        assertThat(tenant).containsEntry("nome", "Aetos Digital").containsEntry("subdominio", "aetos")
                .containsEntry("ativo", true);

        Map<String, Object> usuario = jdbc.queryForMap(
                "SELECT nome, email, senha_hash, ativo, deve_trocar_senha FROM usuario");
        assertThat(usuario).containsEntry("nome", "Mateus Maciel Azevedo")
                .containsEntry("email", "mateusmazevedoo@gmail.com")
                .containsEntry("ativo", true)
                .containsEntry("deve_trocar_senha", true);
        assertThat(new BCryptPasswordEncoder().matches("123456", (String) usuario.get("senha_hash")))
                .as("a senha inicial do master e 123456").isTrue();
        assertThat(new BCryptPasswordEncoder().matches("outra-senha", (String) usuario.get("senha_hash"))).isFalse();

        List<String> perfisDoTenant = jdbc.queryForList("SELECT codigo FROM perfil ORDER BY codigo", String.class);
        List<String> perfisDoMaster = jdbc.queryForList("""
                SELECT p.codigo FROM usuario_perfil up JOIN perfil p
                  ON p.tenant_id = up.tenant_id AND p.id = up.perfil_id ORDER BY p.codigo""", String.class);
        assertThat(perfisDoTenant).hasSize(9).contains("MASTER", "ADMIN_LOCAL", "PREFEITO", "TERCEIRIZADA");
        assertThat(perfisDoMaster).isEqualTo(perfisDoTenant);   // vinculado a todos
    }

    @Test
    @DisplayName("V4 desligada (dados_teste=false): so existe o municipio raiz, nada de Rosario nem Sao Luis")
    void dadosDeTesteDesligados() throws Exception {
        JdbcTemplate jdbc = migrar("false");
        assertThat(jdbc.queryForList("SELECT subdominio FROM tenant", String.class)).containsExactly("aetos");
    }

    @Test
    @DisplayName("V4 ligada: Rosario (#0f172a) e Sao Luis (#7f1d1d), cada um com um PREFEITO que entra com 123456")
    void dadosDeTesteDosMunicipios() throws Exception {
        JdbcTemplate jdbc = migrar("true");

        assertThat(jdbc.queryForList("SELECT subdominio FROM tenant ORDER BY subdominio", String.class))
                .containsExactly("aetos", "rosario", "saoluis");
        assertThat(jdbc.queryForObject("SELECT config #>> '{tema,corPrimaria}' FROM tenant WHERE subdominio = 'rosario'", String.class))
                .isEqualTo("#0f172a");
        assertThat(jdbc.queryForObject("SELECT config #>> '{tema,corPrimaria}' FROM tenant WHERE subdominio = 'saoluis'", String.class))
                .isEqualTo("#7f1d1d");

        // ATENCAO: o migrar() conecta como sig_owner, que e superusuario no contêiner e IGNORA o RLS.
        // Por isso o filtro aqui e explicito (tenant e e-mail). O isolamento por RLS e provado nos testes
        // que rodam como sig_app (IntegrationTestBase).
        for (String[] caso : new String[][] {
                {"rosario", "prefeito@rosario.ma.gov.br"}, {"saoluis", "prefeito@saoluis.ma.gov.br"}}) {
            String tenantId = jdbc.queryForObject("SELECT id::text FROM tenant WHERE subdominio = ?", String.class, caso[0]);
            Map<String, Object> linha = jdbc.execute((java.sql.Connection c) -> {
                try (var st = c.createStatement()) {
                    c.setAutoCommit(false);
                    st.execute("SELECT set_config('app.tenant_id', '" + tenantId + "', true)");
                    try (var rs = st.executeQuery("""
                            SELECT u.email, u.senha_hash, u.deve_trocar_senha,
                                   (SELECT string_agg(p.codigo, ',') FROM usuario_perfil up JOIN perfil p
                                      ON p.tenant_id = up.tenant_id AND p.id = up.perfil_id
                                    WHERE up.usuario_id = u.id) AS perfis
                              FROM usuario u
                             WHERE u.tenant_id = '%s' AND u.email = '%s'""".formatted(tenantId, caso[1]))) {
                        rs.next();
                        return Map.<String, Object>of("email", rs.getString(1), "hash", rs.getString(2),
                                "trocar", rs.getBoolean(3), "perfis", rs.getString(4));
                    } finally {
                        c.rollback();
                    }
                }
            });
            assertThat(linha).containsEntry("email", caso[1]).containsEntry("perfis", "PREFEITO")
                    .containsEntry("trocar", false);
            assertThat(new BCryptPasswordEncoder().matches("123456", (String) linha.get("hash"))).isTrue();
        }
    }

    @Test
    @DisplayName("V5 desligada: nenhuma apuracao nem contrato")
    void dadosDemoDesligados() throws Exception {
        JdbcTemplate jdbc = migrar("false");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant", Integer.class)).isEqualTo(1);   // so o raiz
    }

    @Test
    @DisplayName("V5 ligada: Rosario em 48,00% (verde) e Sao Luis em 53,20% (prudencial), cada contrato na faixa certa")
    void dadosDemoDoPainel() throws Exception {
        JdbcTemplate jdbc = migrar("true");

        // LRF: 48,00% < 48,6% (alerta) e 51,3% (prudencial) <= 53,20% < 54% (limite)
        assertThat(consultar(jdbc, "rosario", "SELECT percentual_pessoal::text AS v FROM lrf_apuracao_mensal WHERE tenant_id = '%s'"))
                .extracting(l -> l.get("v")).containsExactly("48.00");
        assertThat(consultar(jdbc, "saoluis", "SELECT percentual_pessoal::text AS v FROM lrf_apuracao_mensal WHERE tenant_id = '%s'"))
                .extracting(l -> l.get("v")).containsExactly("53.20");

        // dias ate o vencimento, na mesma data de referencia que o painel usa (contagem inclusiva)
        String dias = "SELECT (vigencia_fim_atual - (now() AT TIME ZONE 'America/Sao_Paulo')::date) AS v "
                + "FROM contrato WHERE status = 'VIGENTE' AND tenant_id = '%s' ORDER BY 1";
        assertThat(consultar(jdbc, "rosario", dias)).extracting(l -> ((Number) l.get("v")).intValue())
                .containsExactly(30, 90);
        assertThat(consultar(jdbc, "saoluis", dias)).extracting(l -> ((Number) l.get("v")).intValue())
                .containsExactly(15, 45, 60);
        assertThat(consultar(jdbc, "rosario", "SELECT DISTINCT tipo_objeto AS v FROM contrato WHERE tenant_id = '%s'"))
                .extracting(l -> l.get("v")).containsExactly("SERVICO_CONTINUO");
    }

    /**
     * Roda a consulta no contexto do municipio. O {@code sql} recebe o id do tenant no lugar de {@code %s}.
     * O filtro e feito PELO SQL porque o dono do esquema (superusuario) ignora o RLS.
     */
    private static List<Map<String, Object>> consultar(JdbcTemplate jdbc, String subdominio, String sql) {
        String tenantId = jdbc.queryForObject("SELECT id::text FROM tenant WHERE subdominio = ?", String.class, subdominio);
        return jdbc.execute((java.sql.Connection c) -> {
            c.setAutoCommit(false);
            try (var st = c.createStatement()) {
                st.execute("SELECT set_config('app.tenant_id', '" + tenantId + "', true)");
                var linhas = new java.util.ArrayList<Map<String, Object>>();
                try (var rs = st.executeQuery(sql.formatted(tenantId))) {
                    while (rs.next()) linhas.add(Map.<String, Object>of("v", rs.getObject(1)));
                }
                return linhas;
            } finally {
                c.rollback();
            }
        });
    }

    private JdbcTemplate migrar(String dadosTeste) throws Exception {
        var pg = IntegrationTestBase.POSTGRES;
        Flyway.configure()
                .dataSource(urlDaBase, pg.getUsername(), pg.getPassword())
                .locations("classpath:db/migration")
                .placeholders(Map.of("bootstrap_senha_hash", hashDoApplicationYml(), "dados_teste", dadosTeste))
                .load()
                .migrate();
        return new JdbcTemplate(new DriverManagerDataSource(urlDaBase, pg.getUsername(), pg.getPassword()));
    }

}
