-- Mensagem de saldo insuficiente sem separador de milhar nem casas decimais zeradas (10.000 -> 10).
-- Reescreve so a funcao: o trigger trg_almox_movimento (V23) continua o mesmo.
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
        RAISE EXCEPTION 'Saldo insuficiente: disponivel %, solicitado %',
            RTRIM(RTRIM(v_saldo::text, '0'), '.'),
            RTRIM(RTRIM(NEW.quantidade::text, '0'), '.')
            USING ERRCODE = 'check_violation';
    END IF;

    NEW.saldo_apos := v_saldo + v_delta;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
