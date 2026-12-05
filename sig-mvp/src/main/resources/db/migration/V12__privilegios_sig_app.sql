-- =====================================================================
-- SIG | V12: privilegios EXPLICITOS do usuario da aplicacao (sig_app) no nucleo
--
-- Ate a V11 o sig_app so tinha acesso as tabelas por ALTER DEFAULT PRIVILEGES do script de init
-- do Docker (dev). Em um banco sem esse script (producao, gerenciado) a aplicacao falhava com
-- "permission denied". Esta migracao declara o estado final, independente de default privileges.
--
-- Metodo: 1) revoga tudo do sig_app no nucleo; 2) concede so a matriz abaixo. Assim o resultado
-- nao depende de nenhum padrao herdado do banco.
--
-- Principios:
--   - sig_app nunca recebe TRUNCATE, nunca e dono, nunca e superusuario nem BYPASSRLS.
--   - DELETE fisico so onde o codigo o usa: usuario_perfil (orphanRemoval do Usuario).
--   - historico (processo_movimentacao) e somente leitura; processo e fluxo nunca sao apagados.
--   - RLS nao muda: GRANT nao afeta as policies tenant_isolation (FORCE vale para o dono).
--   - Se o papel sig_app nao existir (ambiente sem a aplicacao), a migracao so registra um aviso.
-- =====================================================================

DO $do$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        RAISE NOTICE 'V12: papel sig_app inexistente; nenhum privilegio concedido.';
        RETURN;
    END IF;

    GRANT USAGE ON SCHEMA public TO sig_app;

    -- 1. Zera o sig_app no nucleo. Isso remove default privileges herdados (ex.: DELETE geral do init
    --    de dev) e qualquer grant de migracao anterior; a matriz abaixo e a unica fonte da verdade.
    REVOKE ALL ON ALL TABLES IN SCHEMA public FROM sig_app;
    REVOKE ALL ON ALL SEQUENCES IN SCHEMA public FROM sig_app;

    -- 2. Tabelas de negocio com tenant_id (RLS FORCE): sem DELETE fisico
    GRANT SELECT, INSERT, UPDATE ON
        contrato,
        aditivo_contrato,
        comprovante_terceirizada,
        folha_mensal_resumo,
        lrf_apuracao_mensal,
        perfil,
        usuario,
        processo,
        fluxo_transicao,
        assinatura_lote,
        assinatura,
        escalonamento_politica
        TO sig_app;

    -- DELETE fisico MANTIDO: o Hibernate apaga usuario_perfil ao trocar perfis (orphanRemoval)
    GRANT SELECT, INSERT, UPDATE, DELETE ON usuario_perfil TO sig_app;

    -- Disparos e eventos: a aplicacao registra e atualiza o estado de entrega, nunca apaga
    GRANT SELECT, INSERT ON escalonamento_disparo TO sig_app;
    GRANT SELECT, INSERT ON evento_outbox TO sig_app;
    GRANT UPDATE (proxima_tentativa_em, tentativas, ultimo_erro, publicado_em) ON evento_outbox TO sig_app;

    -- Historico imutavel: so leitura (a gravacao e feita pela trigger, como dono)
    GRANT SELECT ON processo_movimentacao TO sig_app;

    -- Municipio (tenant): sem RLS (e o que resolve o subdominio). Sem DELETE: municipio nao se apaga pela app.
    GRANT SELECT, INSERT, UPDATE ON tenant TO sig_app;

    -- Views com security_invoker: herdam o RLS das tabelas, o sig_app so precisa do SELECT
    GRANT SELECT ON vw_competencia_pagamento, vw_folha_vigente TO sig_app;

    -- Sequencias (hoje nenhuma; a concessao evita falha quando uma for criada)
    GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO sig_app;
END
$do$;
