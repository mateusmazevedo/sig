package br.com.aetos.sig.shared.tenant;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;

import java.util.UUID;

/**
 * Le os parametros do tenant. A tabela tenant nao tem RLS (ela E o tenant), por isso a consulta
 * filtra explicitamente pelo id do contexto. Tenant inexistente ou inativo => 403.
 */
@Repository
@RequiredArgsConstructor
public class TenantParametrosRepository {

    private final JdbcTemplate jdbc;

    public TenantParametros buscar(UUID tenantId) {
        try {
            return jdbc.queryForObject("""
                    SELECT aditivo_limite_geral_pct, aditivo_limite_reforma_pct, modo_bloqueio_pagamento,
                           lrf_limite_pessoal_pct, lrf_alerta_pct, lrf_prudencial_pct
                      FROM tenant
                     WHERE id = ? AND ativo
                    """,
                    (rs, i) -> new TenantParametros(
                            rs.getBigDecimal(1),
                            rs.getBigDecimal(2),
                            TenantParametros.ModoBloqueio.valueOf(rs.getString(3)),
                            rs.getBigDecimal(4),
                            rs.getBigDecimal(5),
                            rs.getBigDecimal(6)),
                    tenantId);
        } catch (EmptyResultDataAccessException e) {
            throw new AccessDeniedException("Municipio inexistente ou inativo");
        }
    }
}
