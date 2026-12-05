-- =====================================================================
-- SIG | V2: autenticacao nativa (usuario, perfil, usuario_perfil)
-- Tudo amarrado a tenant_id, com a mesma protecao do V1: chaves compostas que
-- impedem vinculo entre tenants e Row-Level Security com falha fechada.
-- O login e resolvido pelo subdominio do municipio ANTES de consultar usuario,
-- entao o RLS continua valendo ate na tela de login.
-- =====================================================================

-- ---------------------------------------------------------------------
-- PERFIL: os papeis do municipio. Os codigos sao fixos (a aplicacao autoriza por eles).
-- ---------------------------------------------------------------------
CREATE TABLE perfil (
    id          uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   uuid         NOT NULL REFERENCES tenant (id),
    codigo      varchar(30)  NOT NULL,
    nome        varchar(100) NOT NULL,

    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  varchar(100) NOT NULL DEFAULT 'sistema',
    updated_by  varchar(100) NOT NULL DEFAULT 'sistema',
    version     bigint       NOT NULL DEFAULT 0,

    CONSTRAINT uq_perfil_codigo    UNIQUE (tenant_id, codigo),
    CONSTRAINT uq_perfil_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT ck_perfil_codigo    CHECK (codigo IN ('PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'FISCAL',
                                                     'CONTROLE_INTERNO', 'FINANCEIRO', 'TERCEIRIZADA'))
);

-- ---------------------------------------------------------------------
-- USUARIO. E-mail unico POR MUNICIPIO (a mesma pessoa pode existir em dois), sempre minusculo.
-- senha_hash guarda apenas BCrypt. Bloqueio temporario apos tentativas falhas.
-- ---------------------------------------------------------------------
CREATE TABLE usuario (
    id                uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         uuid         NOT NULL REFERENCES tenant (id),
    email             varchar(254) NOT NULL,
    nome              varchar(150) NOT NULL,
    senha_hash        varchar(100) NOT NULL,
    ativo             boolean      NOT NULL DEFAULT true,
    fornecedor_cnpj   varchar(14),                     -- so para usuarios de empresa terceirizada
    tentativas_falhas smallint     NOT NULL DEFAULT 0,
    bloqueado_ate     timestamptz,
    ultimo_login_em   timestamptz,

    created_at        timestamptz  NOT NULL DEFAULT now(),
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    created_by        varchar(100) NOT NULL DEFAULT 'sistema',
    updated_by        varchar(100) NOT NULL DEFAULT 'sistema',
    version           bigint       NOT NULL DEFAULT 0,

    CONSTRAINT uq_usuario_email      UNIQUE (tenant_id, email),
    CONSTRAINT uq_usuario_tenant_id  UNIQUE (tenant_id, id),
    CONSTRAINT ck_usuario_email      CHECK (email = lower(email) AND position('@' IN email) > 1),
    CONSTRAINT ck_usuario_senha      CHECK (senha_hash LIKE '$2%'),   -- somente BCrypt, nunca texto puro
    CONSTRAINT ck_usuario_cnpj       CHECK (fornecedor_cnpj IS NULL OR fornecedor_cnpj ~ '^[0-9]{14}$'),
    CONSTRAINT ck_usuario_tentativas CHECK (tentativas_falhas >= 0)
);

-- ---------------------------------------------------------------------
-- USUARIO_PERFIL
-- ---------------------------------------------------------------------
CREATE TABLE usuario_perfil (
    id          uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   uuid         NOT NULL REFERENCES tenant (id),
    usuario_id  uuid         NOT NULL,
    perfil_id   uuid         NOT NULL,

    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  varchar(100) NOT NULL DEFAULT 'sistema',
    updated_by  varchar(100) NOT NULL DEFAULT 'sistema',
    version     bigint       NOT NULL DEFAULT 0,

    CONSTRAINT fk_up_usuario FOREIGN KEY (tenant_id, usuario_id) REFERENCES usuario (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_up_perfil  FOREIGN KEY (tenant_id, perfil_id)  REFERENCES perfil (tenant_id, id),
    CONSTRAINT uq_usuario_perfil UNIQUE (tenant_id, usuario_id, perfil_id)
);

CREATE INDEX ix_usuario_perfil_usuario ON usuario_perfil (tenant_id, usuario_id);

-- ---------------------------------------------------------------------
-- Todo municipio nasce com os 7 perfis. A funcao ajusta app.tenant_id so durante o INSERT
-- (o RLS exige) e restaura o valor anterior, entao nao interfere na transacao que a chamou.
-- ---------------------------------------------------------------------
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
        (p_tenant, 'TERCEIRIZADA',     'Empresa terceirizada')
    ON CONFLICT (tenant_id, codigo) DO NOTHING;
    PERFORM set_config('app.tenant_id', COALESCE(anterior, ''), true);
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION fn_tenant_provisionar_perfis() RETURNS trigger AS $$
BEGIN
    PERFORM fn_provisionar_perfis(NEW.id);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_tenant_perfis AFTER INSERT ON tenant
    FOR EACH ROW EXECUTE FUNCTION fn_tenant_provisionar_perfis();

SELECT fn_provisionar_perfis(id) FROM tenant;   -- municipios que ja existiam

-- ---------------------------------------------------------------------
-- updated_at e Row-Level Security (mesmo padrao do V1)
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['perfil', 'usuario', 'usuario_perfil']
    LOOP
        EXECUTE format('CREATE TRIGGER trg_%s_updated_at BEFORE UPDATE ON %I
                        FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at()', t, t);
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I
                 USING      (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)
                 WITH CHECK (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)', t);
    END LOOP;
END
$do$;
