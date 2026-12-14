-- =====================================================================
-- SIG | V21: Encaminhamento de processo entre mesas, com guarda no banco
--
-- A mesa (mesa_atual) so muda de duas formas:
--   1) pela tramitacao de STATUS (fluxo; trigger fn_processo_guarda, V8), ou
--   2) pelo ENCAMINHAMENTO (esta migracao): mudanca de mesa SEM mudanca de status. Exige que a aplicacao marque a
--      transacao com app.encaminhamento = 'ok' (set_config local). Sem essa marca, o banco recusa.
-- O destino tem de ser mesa prevista no fluxo do tipo do processo (fluxo_transicao.mesa_destino), mesmo criterio
-- de tenant da trigger de status. O encaminhamento grava o historico (acao ENCAMINHAR) na mesma transacao.
-- =====================================================================

CREATE OR REPLACE FUNCTION fn_processo_encaminhamento() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
    v_fluxo_tenant uuid;
    v_agora        timestamptz := now();
    v_ator         uuid;
    v_motivo       varchar(500);
BEGIN
    IF NEW.mesa_atual IS NOT DISTINCT FROM OLD.mesa_atual THEN
        RETURN NEW;
    END IF;
    IF NEW.status_atual IS DISTINCT FROM OLD.status_atual THEN
        RETURN NEW;   -- troca de mesa pela tramitacao de status: quem trata e fn_processo_guarda
    END IF;

    IF coalesce(current_setting('app.encaminhamento', true), '') <> 'ok' THEN
        RAISE EXCEPTION 'Encaminhamento recusado: a mesa so muda por encaminhamento autorizado'
            USING ERRCODE = '42501';
    END IF;

    SELECT CASE WHEN EXISTS (SELECT 1 FROM fluxo_transicao f WHERE f.tenant_id = OLD.tenant_id AND f.tipo = OLD.tipo)
                THEN OLD.tenant_id END
      INTO v_fluxo_tenant;

    IF NOT EXISTS (SELECT 1 FROM fluxo_transicao f
                    WHERE f.tenant_id IS NOT DISTINCT FROM v_fluxo_tenant
                      AND f.tipo = OLD.tipo
                      AND f.mesa_destino = NEW.mesa_atual) THEN
        RAISE EXCEPTION 'Encaminhamento recusado: % nao e mesa prevista no fluxo do tipo %', NEW.mesa_atual, OLD.tipo
            USING ERRCODE = '23514';
    END IF;

    v_ator   := NULLIF(current_setting('app.ator_id', true), '')::uuid;
    v_motivo := NULLIF(btrim(current_setting('app.encaminhamento_motivo', true)), '');

    INSERT INTO processo_movimentacao
        (tenant_id, processo_id, de_status, para_status, acao, ator_usuario_id,
         mesa_anterior, mesa_nova, tempo_na_mesa, motivo, criado_em)
    VALUES
        (OLD.tenant_id, OLD.id, OLD.status_atual, NEW.status_atual, 'ENCAMINHAR', v_ator,
         OLD.mesa_atual, NEW.mesa_atual, GREATEST(v_agora - OLD.entrou_na_mesa_em, interval '0'), v_motivo, v_agora);

    NEW.entrou_na_mesa_em := v_agora;     -- o relogio da mesa recomeca na nova mesa
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_processo_encaminhamento
    BEFORE UPDATE OF mesa_atual ON processo
    FOR EACH ROW EXECUTE FUNCTION fn_processo_encaminhamento();
