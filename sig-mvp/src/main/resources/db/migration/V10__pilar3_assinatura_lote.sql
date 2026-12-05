-- =====================================================================
-- SIG | V10: Pilar 3, Fase D: ASSINATURA EM LOTE (Gov.br), base estrutural
--
--   assinatura_lote  o lote: quem autorizou, quando (autorizado_em) e em que estado.
--   assinatura       os itens: um processo, na VERSAO do documento que foi enfileirada, com o hash do momento.
--
-- GARANTIAS (de baixo para cima):
--   1. uq_assinatura_versao_ativa: um (processo, versao) so pode estar em UM item PENDENTE ou ASSINADO por
--      municipio. Assinar duas vezes a mesma versao e impossivel, mesmo com dois lotes concorrentes.
--      Um item FALHA nao ocupa a vaga: o processo pode voltar a um lote depois de corrigido.
--   2. Snapshot: versao_documento e hash_documento sao gravados no item e nunca mudam. A revalidacao
--      (Java) compara o snapshot com o processo atual; qualquer divergencia ejeta o item.
--   3. Maquinas de estado por trigger (valem ate para o dono): lote e item so andam nas transicoes previstas.
--   4. RLS FORCE nas duas tabelas; sig_app nao apaga nada.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. ASSINATURA_LOTE
-- ---------------------------------------------------------------------
CREATE TABLE assinatura_lote (
    id                uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id         uuid         NOT NULL REFERENCES tenant (id),
    estado            varchar(30)  NOT NULL DEFAULT 'AGUARDANDO_AUTORIZACAO',
    autor_usuario_id  uuid         NOT NULL,                      -- quem montou o lote (imutavel)
    total_itens       int          NOT NULL,                      -- quantos entraram na criacao (imutavel)
    criado_em         timestamptz  NOT NULL DEFAULT now(),
    autorizado_em     timestamptz,                                -- instante da autorizacao (Gov.br)
    concluido_em      timestamptz,

    created_at        timestamptz  NOT NULL DEFAULT now(),
    updated_at        timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT uq_lote_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT ck_lote_estado CHECK (estado IN
        ('AGUARDANDO_AUTORIZACAO', 'AUTORIZADO', 'CONCLUIDO', 'CONCLUIDO_COM_FALHAS', 'CANCELADO')),
    CONSTRAINT ck_lote_total CHECK (total_itens >= 1),
    CONSTRAINT ck_lote_autorizado CHECK (estado NOT IN ('AUTORIZADO', 'CONCLUIDO', 'CONCLUIDO_COM_FALHAS')
                                         OR autorizado_em IS NOT NULL),
    CONSTRAINT ck_lote_concluido CHECK (estado NOT IN ('CONCLUIDO', 'CONCLUIDO_COM_FALHAS')
                                        OR concluido_em IS NOT NULL)
);

CREATE INDEX ix_lote_estado ON assinatura_lote (tenant_id, estado);

-- ---------------------------------------------------------------------
-- 2. ASSINATURA (itens do lote)
-- ---------------------------------------------------------------------
CREATE TABLE assinatura (
    id                 uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          uuid         NOT NULL REFERENCES tenant (id),
    lote_id            uuid         NOT NULL,
    processo_id        uuid         NOT NULL,
    versao_documento   int          NOT NULL,                     -- snapshot: a versao que foi enfileirada
    hash_documento     char(64)     NOT NULL,                     -- snapshot: o hash daquela versao
    estado             varchar(20)  NOT NULL DEFAULT 'PENDENTE',
    motivo             varchar(120),                              -- codigo de FALHA (ex.: DOCUMENTO_ALTERADO)
    pacote_pkcs7       bytea,                                     -- o envelope assinado (so em ASSINADO)
    assinado_em        timestamptz,
    criado_em          timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_assinatura_lote FOREIGN KEY (tenant_id, lote_id) REFERENCES assinatura_lote (tenant_id, id),
    CONSTRAINT fk_assinatura_processo FOREIGN KEY (tenant_id, processo_id) REFERENCES processo (tenant_id, id),
    CONSTRAINT uq_assinatura_no_lote UNIQUE (tenant_id, lote_id, processo_id),
    CONSTRAINT ck_assinatura_estado CHECK (estado IN ('PENDENTE', 'ASSINADO', 'FALHA')),
    CONSTRAINT ck_assinatura_versao CHECK (versao_documento >= 1),
    CONSTRAINT ck_assinatura_hash CHECK (hash_documento ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_assinatura_assinado CHECK (estado <> 'ASSINADO'
                                             OR (pacote_pkcs7 IS NOT NULL AND assinado_em IS NOT NULL)),
    CONSTRAINT ck_assinatura_falha CHECK (estado <> 'FALHA' OR motivo IS NOT NULL)
);

-- A GARANTIA: (processo, versao) ocupa no maximo UMA vaga ativa (PENDENTE) ou final (ASSINADO) por municipio.
CREATE UNIQUE INDEX uq_assinatura_versao_ativa
    ON assinatura (tenant_id, processo_id, versao_documento)
    WHERE estado IN ('PENDENTE', 'ASSINADO');

CREATE INDEX ix_assinatura_lote ON assinatura (tenant_id, lote_id);

-- ---------------------------------------------------------------------
-- 3. MAQUINAS DE ESTADO (trigger: vale ate para o dono)
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_lote_guarda() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.tenant_id IS DISTINCT FROM OLD.tenant_id
       OR NEW.autor_usuario_id IS DISTINCT FROM OLD.autor_usuario_id
       OR NEW.total_itens IS DISTINCT FROM OLD.total_itens
       OR NEW.criado_em IS DISTINCT FROM OLD.criado_em THEN
        RAISE EXCEPTION 'assinatura_lote: autor, total e criacao nao podem ser alterados' USING ERRCODE = '23514';
    END IF;

    IF NEW.estado IS DISTINCT FROM OLD.estado THEN
        IF NOT (
               (OLD.estado = 'AGUARDANDO_AUTORIZACAO' AND NEW.estado IN ('AUTORIZADO', 'CANCELADO'))
            OR (OLD.estado = 'AUTORIZADO' AND NEW.estado IN ('CONCLUIDO', 'CONCLUIDO_COM_FALHAS'))
        ) THEN
            RAISE EXCEPTION 'assinatura_lote: transicao % -> % nao permitida', OLD.estado, NEW.estado
                USING ERRCODE = '23514';
        END IF;
    ELSIF OLD.estado IN ('CONCLUIDO', 'CONCLUIDO_COM_FALHAS', 'CANCELADO') THEN
        RAISE EXCEPTION 'assinatura_lote: lote encerrado (%) nao muda', OLD.estado USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_lote_guarda BEFORE UPDATE ON assinatura_lote
    FOR EACH ROW EXECUTE FUNCTION fn_lote_guarda();

CREATE OR REPLACE FUNCTION fn_assinatura_guarda() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.tenant_id IS DISTINCT FROM OLD.tenant_id
       OR NEW.lote_id IS DISTINCT FROM OLD.lote_id
       OR NEW.processo_id IS DISTINCT FROM OLD.processo_id
       OR NEW.versao_documento IS DISTINCT FROM OLD.versao_documento
       OR NEW.hash_documento IS DISTINCT FROM OLD.hash_documento
       OR NEW.criado_em IS DISTINCT FROM OLD.criado_em THEN
        RAISE EXCEPTION 'assinatura: processo, versao e hash do item sao o snapshot e nao mudam'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.estado <> 'PENDENTE' AND NEW.estado IS DISTINCT FROM OLD.estado THEN
        RAISE EXCEPTION 'assinatura: item % e final e nao muda de estado', OLD.estado USING ERRCODE = '23514';
    END IF;
    IF OLD.estado <> 'PENDENTE' AND (NEW.pacote_pkcs7 IS DISTINCT FROM OLD.pacote_pkcs7
                                     OR NEW.motivo IS DISTINCT FROM OLD.motivo) THEN
        RAISE EXCEPTION 'assinatura: item % e final; o pacote e o motivo nao mudam', OLD.estado
            USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_assinatura_guarda BEFORE UPDATE ON assinatura
    FOR EACH ROW EXECUTE FUNCTION fn_assinatura_guarda();

CREATE TRIGGER trg_lote_updated_at BEFORE UPDATE ON assinatura_lote
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();
CREATE TRIGGER trg_assinatura_updated_at BEFORE UPDATE ON assinatura
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();

-- ---------------------------------------------------------------------
-- 4. PRIVILEGIOS (sig_app): sem DELETE em nada
-- ---------------------------------------------------------------------
DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        GRANT SELECT, INSERT, UPDATE ON assinatura_lote TO sig_app;
        GRANT SELECT, INSERT, UPDATE ON assinatura TO sig_app;
        REVOKE DELETE, TRUNCATE ON assinatura_lote FROM sig_app;
        REVOKE DELETE, TRUNCATE ON assinatura FROM sig_app;
    END IF;
END
$do$;

-- ---------------------------------------------------------------------
-- 5. RLS (tenant)
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['assinatura_lote', 'assinatura']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I
                 USING      (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)
                 WITH CHECK (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)', t);
    END LOOP;
END
$do$;
