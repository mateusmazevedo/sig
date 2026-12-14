-- =====================================================================
-- SIG | V22: Acompanhar processo e anotacoes internas
--
-- processo_acompanhamento: quem marcou "acompanhar" (uma marca por usuario e processo).
-- processo_anotacao: observacao interna do processo. Nao e despacho formal e nao sai no PDF. Append-only: o banco
-- recusa UPDATE e DELETE (mesma regra do historico de movimentacao).
-- =====================================================================

CREATE TABLE processo_acompanhamento (
    id              uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid         NOT NULL REFERENCES tenant (id),
    processo_id     uuid         NOT NULL,
    usuario_id      uuid         NOT NULL,
    criado_em       timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_acomp_processo FOREIGN KEY (tenant_id, processo_id) REFERENCES processo (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_acomp UNIQUE (tenant_id, processo_id, usuario_id)
);
CREATE INDEX ix_acomp_usuario ON processo_acompanhamento (tenant_id, usuario_id);

CREATE TABLE processo_anotacao (
    id              uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid          NOT NULL REFERENCES tenant (id),
    processo_id     uuid          NOT NULL,
    autor_usuario_id uuid,
    autor_email     varchar(200)  NOT NULL,
    texto           varchar(1000) NOT NULL,
    criado_em       timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT fk_anotacao_processo FOREIGN KEY (tenant_id, processo_id) REFERENCES processo (tenant_id, id),
    CONSTRAINT ck_anotacao_texto CHECK (length(btrim(texto)) > 0)
);
CREATE INDEX ix_anotacao_processo ON processo_anotacao (tenant_id, processo_id, criado_em);

CREATE OR REPLACE FUNCTION fn_anotacao_imutavel() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'processo_anotacao e append-only: % nao e permitido', TG_OP USING ERRCODE = '42501';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_anotacao_imutavel
    BEFORE UPDATE OR DELETE ON processo_anotacao
    FOR EACH ROW EXECUTE FUNCTION fn_anotacao_imutavel();

ALTER TABLE processo_acompanhamento ENABLE ROW LEVEL SECURITY;
ALTER TABLE processo_acompanhamento FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON processo_acompanhamento
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE processo_anotacao ENABLE ROW LEVEL SECURITY;
ALTER TABLE processo_anotacao FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON processo_anotacao
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON processo_acompanhamento, processo_anotacao FROM sig_app;
        GRANT SELECT, INSERT, DELETE ON processo_acompanhamento TO sig_app;
        GRANT SELECT, INSERT ON processo_anotacao TO sig_app;
    END IF;
END
$do$;
