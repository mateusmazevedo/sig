-- =====================================================================
-- SIG | V23: Almoxarifado (estoque de materiais)
--
-- almox_item: cadastro do material. Nao guarda saldo: o saldo e a soma das movimentacoes.
-- almox_movimentacao: ENTRADA e SAIDA. Append-only (o banco recusa UPDATE e DELETE).
--   O trigger BEFORE INSERT trava o item, calcula o saldo e RECUSA saida que deixaria o saldo negativo.
--   Saida exige secretaria requisitante. saldo_apos fica gravado para a trilha.
-- =====================================================================

CREATE TABLE almox_item (
    id              uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid          NOT NULL REFERENCES tenant (id),
    codigo          varchar(30)   NOT NULL,
    descricao       varchar(200)  NOT NULL,
    unidade         varchar(10)   NOT NULL,
    categoria       varchar(60),
    estoque_minimo  numeric(15,3) NOT NULL DEFAULT 0,
    ativo           boolean       NOT NULL DEFAULT true,
    criado_em       timestamptz   NOT NULL DEFAULT now(),
    atualizado_em   timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT uq_almox_item_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_almox_item_codigo    UNIQUE (tenant_id, codigo),
    CONSTRAINT ck_almox_item_minimo    CHECK (estoque_minimo >= 0),
    CONSTRAINT ck_almox_item_descricao CHECK (length(btrim(descricao)) > 0)
);

CREATE TABLE almox_movimentacao (
    id              uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid          NOT NULL REFERENCES tenant (id),
    item_id         uuid          NOT NULL,
    tipo            varchar(10)   NOT NULL,
    quantidade      numeric(15,3) NOT NULL,
    saldo_apos      numeric(15,3),
    secretaria_id   uuid,
    documento       varchar(60),
    observacao      varchar(300),
    ator            varchar(200)  NOT NULL,
    criado_em       timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT fk_almox_mov_item       FOREIGN KEY (tenant_id, item_id) REFERENCES almox_item (tenant_id, id),
    CONSTRAINT fk_almox_mov_secretaria FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id),
    CONSTRAINT ck_almox_mov_tipo       CHECK (tipo IN ('ENTRADA', 'SAIDA')),
    CONSTRAINT ck_almox_mov_qtd        CHECK (quantidade > 0),
    CONSTRAINT ck_almox_mov_saida      CHECK (tipo = 'ENTRADA' OR secretaria_id IS NOT NULL)
);
CREATE INDEX ix_almox_mov_item ON almox_movimentacao (tenant_id, item_id, criado_em);

CREATE OR REPLACE FUNCTION fn_almox_movimento() RETURNS trigger AS $$
DECLARE
    v_ativo boolean;
    v_saldo numeric(15,3);
    v_delta numeric(15,3);
BEGIN
    -- trava o item: duas saidas simultaneas nao leem o mesmo saldo
    SELECT ativo INTO v_ativo FROM almox_item WHERE id = NEW.item_id AND tenant_id = NEW.tenant_id FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Item de almoxarifado inexistente' USING ERRCODE = 'foreign_key_violation';
    END IF;
    IF NOT v_ativo THEN
        RAISE EXCEPTION 'Item inativo nao recebe movimentacao' USING ERRCODE = 'check_violation';
    END IF;

    SELECT COALESCE(SUM(CASE WHEN tipo = 'ENTRADA' THEN quantidade ELSE -quantidade END), 0)
      INTO v_saldo
      FROM almox_movimentacao
     WHERE item_id = NEW.item_id AND tenant_id = NEW.tenant_id;

    v_delta := CASE WHEN NEW.tipo = 'ENTRADA' THEN NEW.quantidade ELSE -NEW.quantidade END;
    IF v_saldo + v_delta < 0 THEN
        RAISE EXCEPTION 'Saldo insuficiente: disponivel %, solicitado %', v_saldo, NEW.quantidade
            USING ERRCODE = 'check_violation';
    END IF;

    NEW.saldo_apos := v_saldo + v_delta;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_almox_movimento BEFORE INSERT ON almox_movimentacao
    FOR EACH ROW EXECUTE FUNCTION fn_almox_movimento();

CREATE OR REPLACE FUNCTION fn_almox_mov_imutavel() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Movimentacao de almoxarifado e imutavel (append-only)' USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_almox_mov_imutavel BEFORE UPDATE OR DELETE ON almox_movimentacao
    FOR EACH ROW EXECUTE FUNCTION fn_almox_mov_imutavel();

CREATE OR REPLACE FUNCTION fn_almox_item_atualiza() RETURNS trigger AS $$
BEGIN
    NEW.atualizado_em := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_almox_item_atualiza BEFORE UPDATE ON almox_item
    FOR EACH ROW EXECUTE FUNCTION fn_almox_item_atualiza();

ALTER TABLE almox_item ENABLE ROW LEVEL SECURITY;
ALTER TABLE almox_item FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON almox_item
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE almox_movimentacao ENABLE ROW LEVEL SECURITY;
ALTER TABLE almox_movimentacao FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON almox_movimentacao
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON almox_item, almox_movimentacao FROM sig_app;
        GRANT SELECT, INSERT, UPDATE ON almox_item TO sig_app;
        GRANT SELECT, INSERT ON almox_movimentacao TO sig_app;
    END IF;
END
$do$;
