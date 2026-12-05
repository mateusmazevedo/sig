-- =====================================================================
-- SIG | V3: gestao de acessos + bootstrap do primeiro administrador
--
-- 1. Novos perfis: ADMIN_LOCAL (administra os usuarios do proprio municipio) e MASTER (equipe da
--    plataforma; so existe no municipio raiz).
-- 2. usuario.deve_trocar_senha: senha provisoria (bootstrap e redefinicao) exige troca.
-- 3. Bootstrap ("ovo e galinha"): municipio raiz "Aetos Digital" + usuario master com TODOS os perfis.
--
-- ATENCAO: a senha inicial do master e CONHECIDA (123456). O hash vem do placeholder Flyway
-- ${bootstrap_senha_hash} (application.yml), cujo padrao e o hash de 123456 e que se sobrescreve com a
-- variavel SIG_BOOTSTRAP_SENHA_HASH. Fora do desenvolvimento, sobrescreva ANTES da primeira subida.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Perfis
-- ---------------------------------------------------------------------
ALTER TABLE perfil DROP CONSTRAINT ck_perfil_codigo;
ALTER TABLE perfil ADD CONSTRAINT ck_perfil_codigo
    CHECK (codigo IN ('PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'FISCAL', 'CONTROLE_INTERNO',
                      'FINANCEIRO', 'TERCEIRIZADA', 'ADMIN_LOCAL', 'MASTER'));

-- Todo municipio nasce tambem com ADMIN_LOCAL (MASTER nao: e so do municipio raiz).
CREATE OR REPLACE FUNCTION fn_provisionar_perfis(p_tenant uuid) RETURNS void AS $$
DECLARE
    anterior text := current_setting('app.tenant_id', true);
BEGIN
    PERFORM set_config('app.tenant_id', p_tenant::text, true);
    INSERT INTO perfil (tenant_id, codigo, nome) VALUES
        (p_tenant, 'PREFEITO',         'Prefeito(a)'),
        (p_tenant, 'SECRETARIO',       'Secretario(a)'),
        (p_tenant, 'GESTOR_CONTRATO',  'Gestor de contrato'),
        (p_tenant, 'FISCAL',           'Fiscal de contrato'),
        (p_tenant, 'CONTROLE_INTERNO', 'Controle interno'),
        (p_tenant, 'FINANCEIRO',       'Financeiro'),
        (p_tenant, 'TERCEIRIZADA',     'Empresa terceirizada'),
        (p_tenant, 'ADMIN_LOCAL',      'Administrador local')
    ON CONFLICT (tenant_id, codigo) DO NOTHING;
    PERFORM set_config('app.tenant_id', COALESCE(anterior, ''), true);
END;
$$ LANGUAGE plpgsql;

SELECT fn_provisionar_perfis(id) FROM tenant;   -- municipios existentes ganham ADMIN_LOCAL

-- ---------------------------------------------------------------------
-- 2. Troca obrigatoria de senha
-- ---------------------------------------------------------------------
ALTER TABLE usuario ADD COLUMN deve_trocar_senha boolean NOT NULL DEFAULT false;

-- ---------------------------------------------------------------------
-- 3. Bootstrap: municipio raiz + master
-- O trigger de tenant cria os perfis comuns; aqui entram o MASTER e o vinculo do usuario a TODOS.
-- app.tenant_id e definido para a transacao porque o RLS (FORCE) vale ate para o dono das tabelas.
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    v_tenant  uuid := '00000000-0000-4000-8000-000000a370a1';
    v_usuario uuid := '00000000-0000-4000-8000-000000a370a2';
BEGIN
    -- cnpj e uf sao PLACEHOLDERS (colunas obrigatorias): ajuste depois com os dados reais da Aetos Digital
    INSERT INTO tenant (id, nome, cnpj, uf, subdominio, config)
    VALUES (v_tenant, 'Aetos Digital', '00000000000000', 'MA', 'aetos',
            '{"tema": {"corPrimaria": "#0f172a", "corSecundaria": "#6366f1"}}'::jsonb);

    PERFORM set_config('app.tenant_id', v_tenant::text, true);

    INSERT INTO perfil (tenant_id, codigo, nome)
    VALUES (v_tenant, 'MASTER', 'Administrador master');

    INSERT INTO usuario (id, tenant_id, email, nome, senha_hash, deve_trocar_senha)
    VALUES (v_usuario, v_tenant, 'mateusmazevedoo@gmail.com', 'Mateus Maciel Azevedo',
            '${bootstrap_senha_hash}', true);

    INSERT INTO usuario_perfil (tenant_id, usuario_id, perfil_id)
    SELECT v_tenant, v_usuario, id FROM perfil WHERE tenant_id = v_tenant;   -- todos os perfis do sistema

    PERFORM set_config('app.tenant_id', '', true);
END
$do$;
