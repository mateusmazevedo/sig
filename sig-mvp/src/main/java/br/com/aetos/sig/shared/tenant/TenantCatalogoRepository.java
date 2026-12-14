package br.com.aetos.sig.shared.tenant;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Catalogo de municipios. A tabela tenant nao tem RLS (ela E o tenant), entao estas consultas
 * ficam restritas por codigo ao que e publico: identificacao e tema visual. Nada financeiro.
 * Tema vem de tenant.config -> {"tema": {"brasaoUrl": "...", "corPrimaria": "#RRGGBB", "corSecundaria": "#RRGGBB"}}.
 */
@Repository
@RequiredArgsConstructor
public class TenantCatalogoRepository {

    public record TenantResumo(UUID id, String nome, String brasaoUrl, String corPrimaria, String corSecundaria) {}

    private static final String SELECT = """
            SELECT id, nome,
                   config #>> '{tema,brasaoUrl}',
                   config #>> '{tema,corPrimaria}',
                   config #>> '{tema,corSecundaria}'
              FROM tenant
            """;

    private static final RowMapper<TenantResumo> MAPEADOR = (rs, i) -> new TenantResumo(
            rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5));

    private final JdbcTemplate jdbc;

    public Optional<TenantResumo> porSubdominio(String subdominio) {
        return jdbc.query(SELECT + " WHERE subdominio = ? AND ativo", MAPEADOR, subdominio).stream().findFirst();
    }

    /** Municipios ativos (para os jobs de fundo, que rodam sem requisicao). Sem RLS: a tabela tenant e o catalogo. */
    public List<UUID> idsAtivos() {
        return jdbc.queryForList("SELECT id FROM tenant WHERE ativo ORDER BY id", UUID.class);
    }

    public Optional<TenantResumo> porId(UUID id) {
        return jdbc.query(SELECT + " WHERE id = ? AND ativo", MAPEADOR, id).stream().findFirst();
    }

    /** Subdominio do municipio (ele escolhe o redirect_uri do Gov.br). */
    public Optional<String> subdominioDe(UUID id) {
        return jdbc.queryForList("SELECT subdominio FROM tenant WHERE id = ? AND ativo", String.class, id).stream().findFirst();
    }
}
