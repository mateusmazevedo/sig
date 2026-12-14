package br.com.aetos.sig.patrimonio;

import br.com.aetos.sig.auditoria.AuditoriaService;
import br.com.aetos.sig.shared.error.ConflitoException;
import br.com.aetos.sig.shared.error.ErroBanco;
import br.com.aetos.sig.shared.error.RecursoNaoEncontradoException;
import br.com.aetos.sig.shared.error.RegraNegocioException;
import br.com.aetos.sig.shared.security.UsuarioAtual;
import br.com.aetos.sig.shared.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Patrimonio: bens tombados. Localizacao e situacao mudam so por movimentacao (guarda no banco, V24).
 * Bem baixado nao recebe movimentacao. Movimentacao e append-only.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PatrimonioService {

    private static final String SELECT_BEM = """
            SELECT b.id, b.tombamento, b.descricao, b.categoria, b.valor_aquisicao, b.data_aquisicao,
                   b.secretaria_id, s.nome AS secretaria, b.local_fisico, b.situacao
              FROM pat_bem b
              JOIN secretaria s ON s.id = b.secretaria_id AND s.tenant_id = b.tenant_id
            """;

    private final JdbcTemplate jdbc;
    private final AuditoriaService auditoria;

    public record Bem(UUID id, String tombamento, String descricao, String categoria, BigDecimal valorAquisicao,
                      LocalDate dataAquisicao, UUID secretariaId, String secretaria, String localFisico,
                      String situacao) {}

    public record Movimento(UUID id, String tipo, UUID deSecretariaId, String deSecretaria, UUID paraSecretariaId,
                            String paraSecretaria, String motivo, String ator, Instant criadoEm) {}

    private static Bem mapear(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Bem(rs.getObject("id", UUID.class), rs.getString("tombamento"), rs.getString("descricao"),
                rs.getString("categoria"), rs.getBigDecimal("valor_aquisicao"),
                rs.getObject("data_aquisicao", LocalDate.class), rs.getObject("secretaria_id", UUID.class),
                rs.getString("secretaria"), rs.getString("local_fisico"), rs.getString("situacao"));
    }

    public List<Bem> bens(String termo, UUID secretariaId, String situacao) {
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder(SELECT_BEM).append(" WHERE 1=1");
        if (termo != null && !termo.isBlank()) {
            String t = "%" + termo.trim().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
            sql.append(" AND (lower(b.descricao) LIKE ? ESCAPE '\\' OR lower(b.tombamento) LIKE ? ESCAPE '\\')");
            args.add(t);
            args.add(t);
        }
        if (secretariaId != null) {
            sql.append(" AND b.secretaria_id = ?");
            args.add(secretariaId);
        }
        if (situacao != null && !situacao.isBlank()) {
            sql.append(" AND b.situacao = ?");
            args.add(situacao);
        }
        sql.append(" ORDER BY b.tombamento LIMIT 300");
        return jdbc.query(sql.toString(), (rs, n) -> mapear(rs), args.toArray());
    }

    public Bem bem(UUID id) {
        List<Bem> l = jdbc.query(SELECT_BEM + " WHERE b.id = ? AND b.tenant_id = ?",
                (rs, n) -> mapear(rs), id, TenantContext.require());
        if (l.isEmpty()) throw new RecursoNaoEncontradoException("Bem patrimonial", id);
        return l.get(0);
    }

    public List<Movimento> movimentos(UUID bemId) {
        bem(bemId);
        return jdbc.query("""
                SELECT m.id, m.tipo, m.de_secretaria_id, sd.nome AS de_secretaria,
                       m.para_secretaria_id, sp.nome AS para_secretaria, m.motivo, m.ator, m.criado_em
                  FROM pat_movimentacao m
                  JOIN secretaria sd ON sd.id = m.de_secretaria_id AND sd.tenant_id = m.tenant_id
                  LEFT JOIN secretaria sp ON sp.id = m.para_secretaria_id AND sp.tenant_id = m.tenant_id
                 WHERE m.bem_id = ? AND m.tenant_id = ?
                 ORDER BY m.criado_em DESC LIMIT 200
                """, (rs, n) -> new Movimento(rs.getObject("id", UUID.class), rs.getString("tipo"),
                rs.getObject("de_secretaria_id", UUID.class), rs.getString("de_secretaria"),
                rs.getObject("para_secretaria_id", UUID.class), rs.getString("para_secretaria"),
                rs.getString("motivo"), rs.getString("ator"), instante(rs.getTimestamp("criado_em"))),
                bemId, TenantContext.require());
    }

    @Transactional
    public UUID criarBem(PatrimonioDto.CriarBem r) {
        UUID tenant = TenantContext.require();
        String tombamento = r.tombamento().trim().toUpperCase();
        Integer existe = jdbc.queryForObject("SELECT count(*) FROM pat_bem WHERE tenant_id = ? AND tombamento = ?",
                Integer.class, tenant, tombamento);
        if (existe != null && existe > 0) {
            throw new ConflitoException("Já existe bem com o tombamento " + tombamento);
        }
        Integer sec = jdbc.queryForObject("SELECT count(*) FROM secretaria WHERE tenant_id = ? AND id = ?",
                Integer.class, tenant, r.secretariaId());
        if (sec == null || sec == 0) throw new RecursoNaoEncontradoException("Secretaria", r.secretariaId());
        UUID id = jdbc.queryForObject("""
                INSERT INTO pat_bem (tenant_id, tombamento, descricao, categoria, valor_aquisicao, data_aquisicao,
                                     secretaria_id, local_fisico)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, tenant, tombamento, r.descricao().trim(), blankToNull(r.categoria()),
                r.valorAquisicao(), r.dataAquisicao(), r.secretariaId(), blankToNull(r.localFisico()));
        auditoria.registrar("PATRIMONIO_BEM_CADASTRADO", "pat_bem", id, tombamento);
        return id;
    }

    @Transactional
    public Movimento movimentar(UUID bemId, PatrimonioDto.Movimentar r) {
        UUID tenant = TenantContext.require();
        Bem atual = bem(bemId);
        if ("BAIXADO".equals(atual.situacao())) {
            throw RegraNegocioException.of("BEM_BAIXADO", "Bem baixado não pode ser movimentado");
        }
        boolean transferencia = "TRANSFERENCIA".equals(r.tipo());
        if (transferencia && r.paraSecretariaId() == null) {
            throw RegraNegocioException.of("DESTINO_OBRIGATORIO", "Transferência exige a secretaria de destino");
        }
        if (transferencia && r.paraSecretariaId().equals(atual.secretariaId())) {
            throw RegraNegocioException.of("DESTINO_IGUAL_ORIGEM", "O bem já está nessa secretaria");
        }
        if (transferencia) {
            Integer n = jdbc.queryForObject("SELECT count(*) FROM secretaria WHERE tenant_id = ? AND id = ?",
                    Integer.class, tenant, r.paraSecretariaId());
            if (n == null || n == 0) throw new RecursoNaoEncontradoException("Secretaria", r.paraSecretariaId());
        }
        String ator = UsuarioAtual.nome();
        try {
            UUID id = jdbc.queryForObject("""
                    INSERT INTO pat_movimentacao (tenant_id, bem_id, tipo, de_secretaria_id, para_secretaria_id, motivo, ator)
                    VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                    """, UUID.class, tenant, bemId, r.tipo(), atual.secretariaId(),
                    transferencia ? r.paraSecretariaId() : null, r.motivo().trim(), ator);
            auditoria.registrar("PATRIMONIO_" + r.tipo(), "pat_bem", bemId, r.motivo().trim());
            return movimentos(bemId).stream().filter(m -> m.id().equals(id)).findFirst().orElseThrow();
        } catch (DataAccessException e) {
            throw ErroBanco.se(e, "MOVIMENTO_RECUSADO");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static Instant instante(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
