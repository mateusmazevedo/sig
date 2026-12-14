-- =====================================================================
-- SIG | V24: Patrimonio (bens moveis tombados)
--
-- pat_bem: o bem tombado. secretaria_id (responsavel atual) e situacao SO mudam por movimentacao:
--   um guarda no banco recusa a alteracao sem o sinal da movimentacao (mesmo padrao da mesa de processo).
-- pat_movimentacao: TRANSFERENCIA e BAIXA. Append-only. Bem baixado nao recebe mais movimentacao.
-- =====================================================================

CREATE TABLE pat_bem (
    id               uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id        uuid           NOT NULL REFERENCES tenant (id),
    tombamento       varchar(30)    NOT NULL,
    descricao        varchar(200)   NOT NULL,
    categoria        varchar(60),
    valor_aquisicao  numeric(15,2)  NOT NULL,
    data_aquisicao   date           NOT NULL,
    secretaria_id    uuid           NOT NULL,
    local_fisico     varchar(150),
    situacao         varchar(20)    NOT NULL DEFAULT 'EM_USO',
    criado_em        timestamptz    NOT NULL DEFAULT now(),
    atualizado_em    timestamptz    NOT NULL DEFAULT now(),

    CONSTRAINT uq_pat_bem_tenant_id   UNIQUE (tenant_id, id),
    CONSTRAINT uq_pat_bem_tombamento  UNIQUE (tenant_id, tombamento),
    CONSTRAINT fk_pat_bem_secretaria  FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id),
    CONSTRAINT ck_pat_bem_valor       CHECK (valor_aquisicao >= 0),
    CONSTRAINT ck_pat_bem_situacao    CHECK (situacao IN ('EM_USO', 'BAIXADO')),
    CONSTRAINT ck_pat_bem_descricao   CHECK (length(btrim(descricao)) > 0)
);

CREATE TABLE pat_movimentacao (
    id                  uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           uuid          NOT NULL REFERENCES tenant (id),
    bem_id              uuid          NOT NULL,
    tipo                varchar(15)   NOT NULL,
    de_secretaria_id    uuid          NOT NULL,
    para_secretaria_id  uuid,
    motivo              varchar(300)  NOT NULL,
    ator                varchar(200)  NOT NULL,
    criado_em           timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT fk_pat_mov_bem        FOREIGN KEY (tenant_id, bem_id) REFERENCES pat_bem (tenant_id, id),
    CONSTRAINT fk_pat_mov_de         FOREIGN KEY (tenant_id, de_secretaria_id) REFERENCES secretaria (tenant_id, id),
    CONSTRAINT fk_pat_mov_para       FOREIGN KEY (tenant_id, para_secretaria_id) REFERENCES secretaria (tenant_id, id),
    CONSTRAINT ck_pat_mov_tipo       CHECK (tipo IN ('TRANSFERENCIA', 'BAIXA')),
    CONSTRAINT ck_pat_mov_destino    CHECK ((tipo = 'TRANSFERENCIA' AND para_secretaria_id IS NOT NULL
                                            AND para_secretaria_id <> de_secretaria_id)
                                        OR (tipo = 'BAIXA' AND para_secretaria_id IS NULL)),
    CONSTRAINT ck_pat_mov_motivo     CHECK (length(btrim(motivo)) >= 5)
);
CREATE INDEX ix_pat_mov_bem ON pat_movimentacao (tenant_id, bem_id, criado_em);

CREATE OR REPLACE FUNCTION fn_pat_movimento() RETURNS trigger AS $$
DECLARE
    b pat_bem;
BEGIN
    SELECT * INTO b FROM pat_bem WHERE id = NEW.bem_id AND tenant_id = NEW.tenant_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Bem patrimonial inexistente' USING ERRCODE = 'foreign_key_violation';
    END IF;
    IF b.situacao = 'BAIXADO' THEN
        RAISE EXCEPTION 'Bem baixado nao pode ser movimentado' USING ERRCODE = 'check_violation';
    END IF;
    IF NEW.de_secretaria_id IS DISTINCT FROM b.secretaria_id THEN
        RAISE EXCEPTION 'Origem da movimentacao nao confere com o responsavel atual do bem'
            USING ERRCODE = 'check_violation';
    END IF;

    -- sinal de sessao que autoriza o guarda de pat_bem a mudar localizacao/situacao
    PERFORM set_config('app.patrimonio', 'ok', true);
    IF NEW.tipo = 'TRANSFERENCIA' THEN
        UPDATE pat_bem SET secretaria_id = NEW.para_secretaria_id WHERE id = NEW.bem_id AND tenant_id = NEW.tenant_id;
    ELSE
        UPDATE pat_bem SET situacao = 'BAIXADO' WHERE id = NEW.bem_id AND tenant_id = NEW.tenant_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_pat_movimento BEFORE INSERT ON pat_movimentacao
    FOR EACH ROW EXECUTE FUNCTION fn_pat_movimento();

CREATE OR REPLACE FUNCTION fn_pat_bem_guarda() RETURNS trigger AS $$
BEGIN
    IF (NEW.secretaria_id IS DISTINCT FROM OLD.secretaria_id OR NEW.situacao IS DISTINCT FROM OLD.situacao)
       AND current_setting('app.patrimonio', true) IS DISTINCT FROM 'ok' THEN
        RAISE EXCEPTION 'Localizacao e situacao do bem so mudam por movimentacao patrimonial'
            USING ERRCODE = 'insufficient_privilege';
    END IF;
    NEW.atualizado_em := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_pat_bem_guarda BEFORE UPDATE ON pat_bem
    FOR EACH ROW EXECUTE FUNCTION fn_pat_bem_guarda();

CREATE OR REPLACE FUNCTION fn_pat_mov_imutavel() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Movimentacao patrimonial e imutavel (append-only)' USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_pat_mov_imutavel BEFORE UPDATE OR DELETE ON pat_movimentacao
    FOR EACH ROW EXECUTE FUNCTION fn_pat_mov_imutavel();

ALTER TABLE pat_bem ENABLE ROW LEVEL SECURITY;
ALTER TABLE pat_bem FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON pat_bem
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE pat_movimentacao ENABLE ROW LEVEL SECURITY;
ALTER TABLE pat_movimentacao FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON pat_movimentacao
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON pat_bem, pat_movimentacao FROM sig_app;
        GRANT SELECT, INSERT, UPDATE ON pat_bem TO sig_app;
        GRANT SELECT, INSERT ON pat_movimentacao TO sig_app;
    END IF;
END
$do$;
