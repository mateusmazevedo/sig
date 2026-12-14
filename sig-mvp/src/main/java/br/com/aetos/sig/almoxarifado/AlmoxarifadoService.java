package br.com.aetos.sig.almoxarifado;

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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Almoxarifado: itens e movimentacoes. O saldo e a soma das movimentacoes; o trigger do banco (V23) trava o item
 * e recusa saida acima do saldo. Movimentacao e append-only.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AlmoxarifadoService {

    private static final String SALDO = """
            COALESCE((SELECT SUM(CASE WHEN m.tipo = 'ENTRADA' THEN m.quantidade ELSE -m.quantidade END)
                        FROM almox_movimentacao m WHERE m.item_id = i.id AND m.tenant_id = i.tenant_id), 0)
            """;

    private final JdbcTemplate jdbc;
    private final AuditoriaService auditoria;

    public record ItemSaldo(UUID id, String codigo, String descricao, String unidade, String categoria,
                            BigDecimal estoqueMinimo, BigDecimal saldo, boolean ativo, boolean abaixoDoMinimo) {}

    public record Movimento(UUID id, String tipo, BigDecimal quantidade, BigDecimal saldoApos, UUID secretariaId,
                            String secretaria, String documento, String observacao, String ator, Instant criadoEm) {}

    public List<ItemSaldo> itens(String termo, boolean soAbaixoDoMinimo) {
        List<Object> args = new ArrayList<>();
        StringBuilder onde = new StringBuilder("WHERE 1=1");
        if (termo != null && !termo.isBlank()) {
            String t = "%" + escapar(termo.trim().toLowerCase()) + "%";
            onde.append(" AND (lower(i.descricao) LIKE ? ESCAPE '\\' OR lower(i.codigo) LIKE ? ESCAPE '\\')");
            args.add(t);
            args.add(t);
        }
        String sql = """
                SELECT * FROM (
                  SELECT i.id, i.codigo, i.descricao, i.unidade, i.categoria, i.estoque_minimo, i.ativo,
                         %s AS saldo
                    FROM almox_item i %s
                ) t
                """.formatted(SALDO, onde);
        if (soAbaixoDoMinimo) {
            sql += " WHERE t.ativo AND t.estoque_minimo > 0 AND t.saldo <= t.estoque_minimo";
        }
        sql += " ORDER BY t.descricao LIMIT 300";
        return jdbc.query(sql, (rs, n) -> {
            BigDecimal saldo = rs.getBigDecimal("saldo");
            BigDecimal minimo = rs.getBigDecimal("estoque_minimo");
            return new ItemSaldo(rs.getObject("id", UUID.class), rs.getString("codigo"), rs.getString("descricao"),
                    rs.getString("unidade"), rs.getString("categoria"), minimo, saldo, rs.getBoolean("ativo"),
                    rs.getBoolean("ativo") && minimo.signum() > 0 && saldo.compareTo(minimo) <= 0);
        }, args.toArray());
    }

    public ItemSaldo item(UUID id) {
        return consultarItem(id);
    }

    private ItemSaldo consultarItem(UUID id) {
        List<ItemSaldo> l = jdbc.query("""
                SELECT i.id, i.codigo, i.descricao, i.unidade, i.categoria, i.estoque_minimo, i.ativo, %s AS saldo
                  FROM almox_item i WHERE i.id = ? AND i.tenant_id = ?
                """.formatted(SALDO), (rs, n) -> {
            BigDecimal saldo = rs.getBigDecimal("saldo");
            BigDecimal minimo = rs.getBigDecimal("estoque_minimo");
            return new ItemSaldo(rs.getObject("id", UUID.class), rs.getString("codigo"), rs.getString("descricao"),
                    rs.getString("unidade"), rs.getString("categoria"), minimo, saldo, rs.getBoolean("ativo"),
                    rs.getBoolean("ativo") && minimo.signum() > 0 && saldo.compareTo(minimo) <= 0);
        }, id, TenantContext.require());
        if (l.isEmpty()) throw new RecursoNaoEncontradoException("Item de almoxarifado", id);
        return l.get(0);
    }

    public List<Movimento> movimentos(UUID itemId) {
        consultarItem(itemId);
        return jdbc.query("""
                SELECT m.id, m.tipo, m.quantidade, m.saldo_apos, m.secretaria_id, s.nome AS secretaria,
                       m.documento, m.observacao, m.ator, m.criado_em
                  FROM almox_movimentacao m
                  LEFT JOIN secretaria s ON s.id = m.secretaria_id AND s.tenant_id = m.tenant_id
                 WHERE m.item_id = ? AND m.tenant_id = ?
                 ORDER BY m.criado_em DESC LIMIT 200
                """, (rs, n) -> new Movimento(rs.getObject("id", UUID.class), rs.getString("tipo"),
                rs.getBigDecimal("quantidade"), rs.getBigDecimal("saldo_apos"),
                rs.getObject("secretaria_id", UUID.class), rs.getString("secretaria"), rs.getString("documento"),
                rs.getString("observacao"), rs.getString("ator"), instante(rs.getTimestamp("criado_em"))),
                itemId, TenantContext.require());
    }

    @Transactional
    public UUID criarItem(AlmoxarifadoDto.CriarItem r) {
        UUID tenant = TenantContext.require();
        String codigo = r.codigo().trim().toUpperCase();
        Integer existe = jdbc.queryForObject("SELECT count(*) FROM almox_item WHERE tenant_id = ? AND codigo = ?",
                Integer.class, tenant, codigo);
        if (existe != null && existe > 0) {
            throw new ConflitoException("Já existe item com o código " + codigo);
        }
        UUID id = jdbc.queryForObject("""
                INSERT INTO almox_item (tenant_id, codigo, descricao, unidade, categoria, estoque_minimo)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING id
                """, UUID.class, tenant, codigo, r.descricao().trim(), r.unidade().trim(),
                blankToNull(r.categoria()), r.estoqueMinimo() == null ? BigDecimal.ZERO : r.estoqueMinimo());
        auditoria.registrar("ALMOX_ITEM_CRIADO", "almox_item", id, codigo);
        return id;
    }

    @Transactional
    public Movimento movimentar(UUID itemId, AlmoxarifadoDto.Movimentar r) {
        UUID tenant = TenantContext.require();
        consultarItem(itemId);
        boolean saida = "SAIDA".equals(r.tipo());
        if (saida && r.secretariaId() == null) {
            throw RegraNegocioException.of("SECRETARIA_OBRIGATORIA", "Saída exige a secretaria requisitante");
        }
        if (r.secretariaId() != null) {
            Integer n = jdbc.queryForObject("SELECT count(*) FROM secretaria WHERE tenant_id = ? AND id = ?",
                    Integer.class, tenant, r.secretariaId());
            if (n == null || n == 0) throw new RecursoNaoEncontradoException("Secretaria", r.secretariaId());
        }
        String ator = UsuarioAtual.nome();
        Object[] args = {tenant, itemId, r.tipo(), r.quantidade(), r.secretariaId(), blankToNull(r.documento()),
                blankToNull(r.observacao()), ator};
        try {
            Movimento m = jdbc.queryForObject("""
                    INSERT INTO almox_movimentacao (tenant_id, item_id, tipo, quantidade, secretaria_id, documento, observacao, ator)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    RETURNING id, tipo, quantidade, saldo_apos, secretaria_id, documento, observacao, ator, criado_em
                    """, (rs, n) -> new Movimento(rs.getObject("id", UUID.class), rs.getString("tipo"),
                    rs.getBigDecimal("quantidade"), rs.getBigDecimal("saldo_apos"),
                    rs.getObject("secretaria_id", UUID.class), null, rs.getString("documento"),
                    rs.getString("observacao"), rs.getString("ator"), instante(rs.getTimestamp("criado_em"))), args);
            auditoria.registrar("ALMOX_" + r.tipo(), "almox_item", itemId,
                    r.quantidade().toPlainString() + " · saldo após " + m.saldoApos().toPlainString());
            return m;
        } catch (DataAccessException e) {
            throw ErroBanco.se(e, "MOVIMENTO_RECUSADO");
        }
    }

    public List<ItemSaldo> alertas() {
        return itens(null, true);
    }

    private static String escapar(String t) {
        return t.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static Instant instante(Timestamp t) {
        return t == null ? null : t.toInstant();
    }
}
