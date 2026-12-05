-- =====================================================================
-- SIG | V9: Pilar 3, Fase C: MOTOR ANTI-GAVETA (cobranca de processo parado)
--
--   escalonamento_politica  degraus de cobranca: "VIP parado 24 h na mesa de Gabinete -> cobra o Secretario".
--   escalonamento_disparo   UM registro por (processo, degrau, PASSAGEM na mesa): o degrau dispara uma vez por passagem.
--   evento_outbox           Transactional Outbox: o fato "cobrar" nasce NA MESMA TRANSACAO do disparo; um relay
--                           (proxima fase) entrega ao n8n e marca publicado_em. Se a rede cair, o evento fica no banco.
--
-- Garantias, de baixo para cima:
--   1. UNIQUE (tenant, processo, politica, entrou_na_mesa_em): mesmo que dois scanners rodem ao mesmo tempo,
--      so um consegue inserir o disparo (o outro recebe conflito e nao gera evento).
--   2. escalonamento_disparo e append-only (trigger + privilegios): o registro de cobranca nao se edita nem se apaga.
--   3. evento_outbox: chave_idempotencia UNIQUE por tenant; sig_app so atualiza o estado de entrega, nunca o conteudo.
--   4. RLS FORCE nas tres tabelas: cada municipio so ve as proprias cobrancas e eventos.
--
-- DEMONSTRACAO (mesma trava SIG_DADOS_TESTE): Sao Luis tem degraus para ADITIVO VIP em AGUARDANDO_DECISAO_EXECUTIVA
-- (24 h -> Secretario; 72 h -> Prefeito). O processo 2026/0123 (V7) ja esta ha quase 3 dias na mesa: o
-- primeiro scanner emite a cobranca de 24 h e ainda NAO a de 72 h.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. ESCALONAMENTO_POLITICA
-- ---------------------------------------------------------------------
CREATE TABLE escalonamento_politica (
    id              uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid         NOT NULL REFERENCES tenant (id),
    tipo            varchar(40)  NOT NULL,                        -- ex.: ADITIVO
    status_atual    varchar(40)  NOT NULL,                        -- mesa onde a cobranca vale
    prioridade      varchar(10),                                  -- NULL = qualquer prioridade
    degrau          int          NOT NULL,                        -- 1 = primeira cobranca, 2 = escalonamento...
    horas_limite    int          NOT NULL,                        -- horas corridas na mesa (MVP; dias uteis entram depois)
    papel_cobrado   varchar(30)  NOT NULL,                        -- quem recebe a cobranca
    canal           varchar(20)  NOT NULL DEFAULT 'WHATSAPP',
    ativo           boolean      NOT NULL DEFAULT true,

    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      varchar(100) NOT NULL DEFAULT 'sistema',
    updated_by      varchar(100) NOT NULL DEFAULT 'sistema',
    version         bigint       NOT NULL DEFAULT 0,

    CONSTRAINT uq_politica_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_politica_degrau UNIQUE NULLS NOT DISTINCT (tenant_id, tipo, status_atual, prioridade, degrau),
    CONSTRAINT ck_politica_prioridade CHECK (prioridade IS NULL OR prioridade IN ('NORMAL', 'VIP')),
    CONSTRAINT ck_politica_degrau CHECK (degrau >= 1),
    CONSTRAINT ck_politica_horas CHECK (horas_limite > 0),
    CONSTRAINT ck_politica_papel CHECK (papel_cobrado IN
        ('PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'FISCAL', 'CONTROLE_INTERNO', 'FINANCEIRO',
         'TERCEIRIZADA', 'ADMIN_LOCAL', 'MASTER')),
    CONSTRAINT ck_politica_canal CHECK (canal IN ('WHATSAPP'))
);

CREATE INDEX ix_politica_busca ON escalonamento_politica (tenant_id, tipo, status_atual) WHERE ativo;

-- ---------------------------------------------------------------------
-- 2. ESCALONAMENTO_DISPARO (append-only)
-- ---------------------------------------------------------------------
CREATE TABLE escalonamento_disparo (
    id                 uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          uuid         NOT NULL REFERENCES tenant (id),
    processo_id        uuid         NOT NULL,
    politica_id        uuid         NOT NULL,
    entrou_na_mesa_em  timestamptz  NOT NULL,                    -- identifica a PASSAGEM: muda a cada tramitacao
    disparado_em       timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_disparo_processo FOREIGN KEY (tenant_id, processo_id) REFERENCES processo (tenant_id, id),
    CONSTRAINT fk_disparo_politica FOREIGN KEY (tenant_id, politica_id) REFERENCES escalonamento_politica (tenant_id, id),
    CONSTRAINT uq_disparo_passagem UNIQUE (tenant_id, processo_id, politica_id, entrou_na_mesa_em)
);

CREATE OR REPLACE FUNCTION fn_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% e append-only: % nao e permitido', TG_TABLE_NAME, TG_OP USING ERRCODE = '42501';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_disparo_append_only
    BEFORE UPDATE OR DELETE ON escalonamento_disparo
    FOR EACH ROW EXECUTE FUNCTION fn_append_only();

-- ---------------------------------------------------------------------
-- 3. EVENTO_OUTBOX (Transactional Outbox)
-- ---------------------------------------------------------------------
CREATE TABLE evento_outbox (
    id                    uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id             uuid          NOT NULL REFERENCES tenant (id),
    tipo                  varchar(60)   NOT NULL,                -- ex.: ESCALONAMENTO_COBRANCA
    agregado_tipo         varchar(40)   NOT NULL,                -- ex.: PROCESSO
    agregado_id           uuid          NOT NULL,
    chave_idempotencia    varchar(200)  NOT NULL,                -- o mesmo fato nunca vira dois eventos
    payload               jsonb         NOT NULL,                -- o CONTEUDO: imutavel para a aplicacao
    criado_em             timestamptz   NOT NULL DEFAULT now(),

    -- estado de entrega: unico conjunto de colunas que a aplicacao pode atualizar
    proxima_tentativa_em  timestamptz   NOT NULL DEFAULT now(),
    tentativas            int           NOT NULL DEFAULT 0,
    ultimo_erro           varchar(1000),
    publicado_em          timestamptz,

    CONSTRAINT uq_outbox_idempotencia UNIQUE (tenant_id, chave_idempotencia),
    CONSTRAINT ck_outbox_tentativas CHECK (tentativas >= 0)
);

CREATE INDEX ix_outbox_pendente ON evento_outbox (tenant_id, proxima_tentativa_em) WHERE publicado_em IS NULL;

CREATE TRIGGER trg_outbox_conteudo_imutavel
    BEFORE UPDATE ON evento_outbox
    FOR EACH ROW
    WHEN (OLD.payload IS DISTINCT FROM NEW.payload
          OR OLD.tenant_id IS DISTINCT FROM NEW.tenant_id
          OR OLD.chave_idempotencia IS DISTINCT FROM NEW.chave_idempotencia
          OR OLD.tipo IS DISTINCT FROM NEW.tipo
          OR OLD.agregado_id IS DISTINCT FROM NEW.agregado_id)
    EXECUTE FUNCTION fn_append_only();

-- ---------------------------------------------------------------------
-- 4. PRIVILEGIOS (sig_app)
-- ---------------------------------------------------------------------
DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        GRANT SELECT, INSERT, UPDATE ON escalonamento_politica TO sig_app;
        REVOKE DELETE, TRUNCATE ON escalonamento_politica FROM sig_app;   -- degrau se desativa (ativo = false), nunca se apaga

        GRANT SELECT, INSERT ON escalonamento_disparo TO sig_app;
        REVOKE UPDATE, DELETE, TRUNCATE ON escalonamento_disparo FROM sig_app;

        GRANT SELECT, INSERT ON evento_outbox TO sig_app;
        GRANT UPDATE (proxima_tentativa_em, tentativas, ultimo_erro, publicado_em) ON evento_outbox TO sig_app;
        REVOKE DELETE, TRUNCATE ON evento_outbox FROM sig_app;
    END IF;
END
$do$;

-- ---------------------------------------------------------------------
-- 5. RLS (tenant), igual as demais tabelas de tenant
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['escalonamento_politica', 'escalonamento_disparo', 'evento_outbox']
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

CREATE TRIGGER trg_politica_updated_at BEFORE UPDATE ON escalonamento_politica
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();

-- ---------------------------------------------------------------------
-- 6. DEMONSTRACAO (Sao Luis, so com dados_teste)
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    v_sl constant uuid := '00000000-0000-4000-8000-000000a370c1';
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V9: dados de teste desligados (dados_teste=${dados_teste}); nenhum degrau foi criado.';
        RETURN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM tenant WHERE id = v_sl) THEN
        RAISE NOTICE 'V9: municipio de teste da V4 nao existe; nenhum degrau foi criado.';
        RETURN;
    END IF;

    PERFORM set_config('app.tenant_id', v_sl::text, true);
    INSERT INTO escalonamento_politica (tenant_id, tipo, status_atual, prioridade, degrau, horas_limite, papel_cobrado) VALUES
        (v_sl, 'ADITIVO', 'AGUARDANDO_DECISAO_EXECUTIVA', 'VIP', 1, 24, 'SECRETARIO'),
        (v_sl, 'ADITIVO', 'AGUARDANDO_DECISAO_EXECUTIVA', 'VIP', 2, 72, 'PREFEITO');
    PERFORM set_config('app.tenant_id', '', true);
END
$do$;
