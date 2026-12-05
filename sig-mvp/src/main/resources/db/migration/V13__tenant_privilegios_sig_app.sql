-- =====================================================================
-- SIG | V13: restringe o sig_app na tabela tenant (municipio)
--
-- A tabela tenant NAO tem RLS (ela e o catalogo que resolve o subdominio). Antes desta migracao, a V12
-- dava SELECT, INSERT e UPDATE de tabela inteira. Hoje a aplicacao so LE, e so um conjunto de colunas:
--
--   TenantCatalogoRepository    id, nome, subdominio, ativo, config
--   TenantParametrosRepository  aditivo_limite_geral_pct, aditivo_limite_reforma_pct,
--                               modo_bloqueio_pagamento, lrf_limite_pessoal_pct, lrf_alerta_pct,
--                               lrf_prudencial_pct
--
-- Regras aplicadas:
--   - sig_app nao cria nem altera municipio: INSERT e UPDATE saem. Cadastro de municipio e feito pelo dono do
--     esquema (migracao ou operacao), nunca pela API.
--   - SELECT sai da tabela inteira e volta so nas colunas acima. CNPJ, codigo IBGE, UF e auditoria
--     (created_at/by, updated_at/by, version) nao sao lidos pela aplicacao e ficam fora do alcance dela.
--   - Nenhuma entidade JPA mapeia a tabela tenant (verificado), entao o SELECT por colunas nao quebra o Hibernate.
--
-- Se o papel sig_app nao existir, a migracao so registra um aviso (mesmo padrao da V12).
-- =====================================================================

DO $do$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        RAISE NOTICE 'V13: papel sig_app inexistente; nenhum privilegio alterado na tabela tenant.';
        RETURN;
    END IF;

    REVOKE INSERT, UPDATE ON tenant FROM sig_app;
    REVOKE SELECT ON tenant FROM sig_app;

    GRANT SELECT (
        id, nome, subdominio, ativo, config,
        aditivo_limite_geral_pct, aditivo_limite_reforma_pct, modo_bloqueio_pagamento,
        lrf_limite_pessoal_pct, lrf_alerta_pct, lrf_prudencial_pct
    ) ON tenant TO sig_app;
END
$do$;
