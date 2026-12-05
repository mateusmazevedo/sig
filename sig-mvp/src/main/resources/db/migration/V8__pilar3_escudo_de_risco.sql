-- =====================================================================
-- SIG | V8: Pilar 3, Fase B: Escudo de Risco e Modo Despacho
--
-- 1. O processo passa a saber DE QUE CONTRATO trata e QUANTO esta em jogo (contrato_id, valor_envolvido):
--    e com isso que o Escudo de Risco confere o teto de aditivos (Lei 14.133/2021, art. 125).
--    Sao opcionais: um processo que nao mexe em contrato (ou nao tem valor) simplesmente nao tem o que conferir.
-- 2. O MOTIVO da tramitacao ("Devolver" exige um) entra no historico append-only: motivo_pendente no processo
--    (pedido, como acao_pendente) e motivo na movimentacao. A trigger fn_processo_guarda copia e limpa.
-- 3. DADOS DE DEMONSTRACAO (mesma trava SIG_DADOS_TESTE das V4/V5/V7): tres processos na mesa do Prefeito de
--    Sao Luis, um por cor do semaforo (Verde, Amarelo, Vermelho).
-- =====================================================================

ALTER TABLE processo
    ADD COLUMN contrato_id      uuid,
    ADD COLUMN valor_envolvido  numeric(15,2),
    ADD COLUMN motivo_pendente  varchar(500),
    ADD CONSTRAINT fk_processo_contrato FOREIGN KEY (tenant_id, contrato_id) REFERENCES contrato (tenant_id, id),
    ADD CONSTRAINT ck_processo_valor CHECK (valor_envolvido IS NULL OR valor_envolvido > 0);

CREATE INDEX ix_processo_contrato ON processo (tenant_id, contrato_id) WHERE contrato_id IS NOT NULL;

ALTER TABLE processo_movimentacao
    ADD COLUMN motivo varchar(500);

-- a trigger de guarda passa a gravar o motivo (o resto e identico a V6)
CREATE OR REPLACE FUNCTION fn_processo_guarda() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER SET search_path = public, pg_temp AS $$
DECLARE
    v_fluxo_tenant uuid;
    v_aresta       fluxo_transicao%ROWTYPE;
    v_agora        timestamptz := now();
    v_mesa_nova    varchar(60);
    v_sla          int;
BEGIN
    -- o Hibernate lista todas as colunas no UPDATE: sem mudanca de status nao ha o que guardar
    IF NEW.status_atual IS NOT DISTINCT FROM OLD.status_atual THEN
        RETURN NEW;
    END IF;

    IF NEW.acao_pendente IS NULL THEN
        RAISE EXCEPTION 'Tramitacao recusada: o status mudou de % para % sem uma acao informada',
            OLD.status_atual, NEW.status_atual
            USING ERRCODE = '23514';
    END IF;

    SELECT CASE WHEN EXISTS (SELECT 1 FROM fluxo_transicao f WHERE f.tenant_id = OLD.tenant_id AND f.tipo = OLD.tipo)
                THEN OLD.tenant_id END
      INTO v_fluxo_tenant;

    SELECT f.* INTO v_aresta
      FROM fluxo_transicao f
     WHERE f.tenant_id IS NOT DISTINCT FROM v_fluxo_tenant
       AND f.tipo = OLD.tipo
       AND f.status_atual = OLD.status_atual
       AND f.acao = NEW.acao_pendente
       AND f.proximo_status = NEW.status_atual
     LIMIT 1;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Tramitacao recusada: % --(%)--> % nao existe no fluxo do tipo %',
            OLD.status_atual, NEW.acao_pendente, NEW.status_atual, OLD.tipo
            USING ERRCODE = '23514';
    END IF;

    v_mesa_nova := COALESCE(v_aresta.mesa_destino, OLD.mesa_atual);

    INSERT INTO processo_movimentacao
        (tenant_id, processo_id, de_status, para_status, acao, ator_usuario_id,
         mesa_anterior, mesa_nova, tempo_na_mesa, motivo, criado_em)
    VALUES
        (OLD.tenant_id, OLD.id, OLD.status_atual, NEW.status_atual, NEW.acao_pendente, NEW.ator_pendente,
         OLD.mesa_atual, v_mesa_nova, GREATEST(v_agora - OLD.entrou_na_mesa_em, interval '0'),
         NULLIF(btrim(NEW.motivo_pendente), ''), v_agora);

    SELECT min(CASE WHEN NEW.prioridade = 'VIP' THEN COALESCE(f.sla_horas_vip, f.sla_horas) ELSE f.sla_horas END)
      INTO v_sla
      FROM fluxo_transicao f
     WHERE f.tenant_id IS NOT DISTINCT FROM v_fluxo_tenant
       AND f.tipo = OLD.tipo
       AND f.status_atual = NEW.status_atual;

    NEW.mesa_atual        := v_mesa_nova;
    NEW.entrou_na_mesa_em := v_agora;
    NEW.prazo_final       := CASE WHEN v_sla IS NULL THEN NULL ELSE v_agora + make_interval(hours => v_sla) END;
    NEW.acao_pendente     := NULL;     -- consumidos: a proxima mudanca de status exige pedido novo
    NEW.ator_pendente     := NULL;
    NEW.motivo_pendente   := NULL;
    RETURN NEW;
END;
$$;

-- ---------------------------------------------------------------------
-- DEMONSTRACAO: a mesa do Prefeito de Sao Luis, um processo por cor do semaforo.
-- Teto de aditivos de cada contrato (V5): 087 = 25% de 38,5 mi = 9.625.000; 112 = 25% de 12,8 mi = 3.200.000;
-- 056 = 25% de 4,2 mi = 1.050.000. Nenhum tem aditivo acumulado, entao o uso do teto e valor / teto.
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    v_sl    constant uuid := '00000000-0000-4000-8000-000000a370c1';
    v_proc  constant uuid := '00000000-0000-4000-8000-000000a370d1';   -- V7
    u_ctrl  constant uuid := '00000000-0000-4000-8000-000000a370d4';   -- V7: controlador interno
    p_amar  constant uuid := '00000000-0000-4000-8000-000000a370e1';
    p_verm  constant uuid := '00000000-0000-4000-8000-000000a370e2';
    agora   constant timestamptz := now();
    c_asf   uuid;
    c_mer   uuid;
    c_tec   uuid;
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V8: dados de teste desligados (dados_teste=${dados_teste}); nada foi inserido.';
        RETURN;
    END IF;

    PERFORM set_config('app.tenant_id', v_sl::text, true);

    IF NOT EXISTS (SELECT 1 FROM processo WHERE id = v_proc) THEN
        RAISE NOTICE 'V8: processo de demonstracao da V7 nao existe; nada foi inserido.';
        PERFORM set_config('app.tenant_id', '', true);
        RETURN;
    END IF;

    SELECT id INTO c_asf FROM contrato WHERE numero = '087' AND ano = 2024;
    SELECT id INTO c_mer FROM contrato WHERE numero = '112' AND ano = 2025;
    SELECT id INTO c_tec FROM contrato WHERE numero = '056' AND ano = 2025;
    IF c_asf IS NULL OR c_mer IS NULL OR c_tec IS NULL THEN
        RAISE NOTICE 'V8: contratos de demonstracao da V5 nao existem; nada foi inserido.';
        PERFORM set_config('app.tenant_id', '', true);
        RETURN;
    END IF;

    -- VERDE: o aditivo da pavimentacao (V7) usa 20% do teto
    UPDATE processo
       SET contrato_id = c_asf, valor_envolvido = 1925000.00,
           assunto = 'Aditivo de prazo e valor da pavimentação asfáltica (Contrato 087/2024)'
     WHERE id = v_proc;

    INSERT INTO processo (id, tenant_id, numero, tipo, assunto, prioridade, status_atual, mesa_atual,
                          entrou_na_mesa_em, prazo_final, contrato_id, valor_envolvido, created_at, updated_at)
    VALUES
        -- AMARELO: acrescimo de 2,7 mi na merenda escolar = 84,4% do teto (21,1% do valor inicial)
        (p_amar, v_sl, '2026/0131', 'ADITIVO',
         'Aditivo de quantitativo da merenda escolar (Contrato 112/2025)', 'NORMAL',
         'AGUARDANDO_DECISAO_EXECUTIVA', 'GABINETE',
         agora - interval '5 hours', agora - interval '5 hours' + interval '72 hours',
         c_mer, 2700000.00, agora - interval '6 days', agora - interval '5 hours'),
        -- VERMELHO: acrescimo de 1,4 mi no sistema de gestao = 133% do teto (33,3% do valor inicial)
        (p_verm, v_sl, '2026/0138', 'ADITIVO',
         'Aditivo de valor do sistema de gestão pública (Contrato 056/2025)', 'NORMAL',
         'AGUARDANDO_DECISAO_EXECUTIVA', 'GABINETE',
         agora - interval '1 day 2 hours', agora - interval '1 day 2 hours' + interval '72 hours',
         c_tec, 1400000.00, agora - interval '8 days', agora - interval '1 day 2 hours');

    INSERT INTO processo_movimentacao (tenant_id, processo_id, de_status, para_status, acao, ator_usuario_id,
                                       mesa_anterior, mesa_nova, tempo_na_mesa, criado_em) VALUES
        (v_sl, p_amar, 'ANALISE_CONTROLE_INTERNO', 'AGUARDANDO_DECISAO_EXECUTIVA', 'CONCLUIR_ANALISE', u_ctrl,
         'CONTROLE_INTERNO', 'GABINETE', interval '1 day 6 hours', agora - interval '5 hours'),
        (v_sl, p_verm, 'ANALISE_CONTROLE_INTERNO', 'AGUARDANDO_DECISAO_EXECUTIVA', 'CONCLUIR_ANALISE', u_ctrl,
         'CONTROLE_INTERNO', 'GABINETE', interval '2 days 1 hour', agora - interval '1 day 2 hours');

    PERFORM set_config('app.tenant_id', '', true);
END
$do$;
