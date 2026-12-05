-- =====================================================================
-- SIG | V7: processo de DEMONSTRACAO com historico (DESENVOLVIMENTO), para a tela da linha do tempo
--
-- Prefeitura de Sao Luis: o aditivo de prazo da pavimentacao (contrato 087/2024) percorreu tres mesas e esta
-- PARADO no Gabinete ha quase 3 dias (processo VIP: o prazo era de 24 h, entao esta atrasado).
--   Elaboracao        2 d 4 h   (Gestor de Contratos, ENVIAR)
--   Parecer juridico  2 d 18 h  (Procurador, EMITIR_PARECER)
--   Controle interno  1 d 3 h   (Controlador, CONCLUIR_ANALISE)
--   Gabinete          ~2 d 23 h e contando (aguardando a decisao do Prefeito)
--
-- DADOS FICTICIOS, mesma trava de V4/V5: so roda com o placeholder Flyway ${dados_teste} = 'true' e se os
-- municipios da V4 existirem. As pessoas abaixo sao FUNCOES ficticias (senha 123456, so desenvolvimento).
-- A trigger do banco nao permite UPDATE no historico, mas o dono pode INSERIR: e assim que a demo grava o
-- passado (em producao so a trigger fn_processo_guarda escreve movimentacoes).
-- =====================================================================
DO $do$
DECLARE
    v_hash  constant text := '$2a$12$hDs2ylCREffxnbmRlRKYeeRjwYjcJXc.GPFeATMCnt.LI8yC7z0IG';   -- 123456
    v_sl    constant uuid := '00000000-0000-4000-8000-000000a370c1';
    v_proc  constant uuid := '00000000-0000-4000-8000-000000a370d1';
    u_gest  constant uuid := '00000000-0000-4000-8000-000000a370d2';
    u_proc  constant uuid := '00000000-0000-4000-8000-000000a370d3';
    u_ctrl  constant uuid := '00000000-0000-4000-8000-000000a370d4';
    agora   constant timestamptz := now();
    t1      constant timestamptz := agora - interval '9 days' + interval '2 days 4 hours';
    t2      constant timestamptz := t1 + interval '2 days 18 hours';
    t3      constant timestamptz := t2 + interval '1 day 3 hours';
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V7: dados de teste desligados (dados_teste=${dados_teste}); nada foi inserido.';
        RETURN;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM tenant WHERE id = v_sl) THEN
        RAISE NOTICE 'V7: municipio de teste da V4 nao existe; nada foi inserido.';
        RETURN;
    END IF;

    PERFORM set_config('app.tenant_id', v_sl::text, true);

    INSERT INTO usuario (id, tenant_id, email, nome, senha_hash, deve_trocar_senha) VALUES
        (u_gest, v_sl, 'gestor@saoluis.ma.gov.br',   'Gestor de Contratos', v_hash, false),
        (u_proc, v_sl, 'procurador@saoluis.ma.gov.br', 'Procurador Municipal', v_hash, false),
        (u_ctrl, v_sl, 'controle@saoluis.ma.gov.br', 'Controlador Interno',  v_hash, false);
    INSERT INTO usuario_perfil (tenant_id, usuario_id, perfil_id)
    SELECT v_sl, x.u, p.id FROM (VALUES (u_gest, 'GESTOR_CONTRATO'), (u_proc, 'SECRETARIO'), (u_ctrl, 'CONTROLE_INTERNO')) AS x(u, cod)
      JOIN perfil p ON p.tenant_id = v_sl AND p.codigo = x.cod;

    INSERT INTO processo (id, tenant_id, numero, tipo, assunto, prioridade, status_atual, mesa_atual,
                          entrou_na_mesa_em, prazo_final, created_at, updated_at)
    VALUES (v_proc, v_sl, '2026/0123', 'ADITIVO',
            'Aditivo de prazo da pavimentação asfáltica (Contrato 087/2024)', 'VIP',
            'AGUARDANDO_DECISAO_EXECUTIVA', 'GABINETE', t3, t3 + interval '24 hours',
            agora - interval '9 days', t3);

    INSERT INTO processo_movimentacao (tenant_id, processo_id, de_status, para_status, acao, ator_usuario_id,
                                       mesa_anterior, mesa_nova, tempo_na_mesa, criado_em) VALUES
        (v_sl, v_proc, 'ELABORACAO',               'PARECER_JURIDICO',             'ENVIAR',           u_gest,
         'GESTAO_CONTRATOS', 'PROCURADORIA',     interval '2 days 4 hours',  t1),
        (v_sl, v_proc, 'PARECER_JURIDICO',         'ANALISE_CONTROLE_INTERNO',     'EMITIR_PARECER',   u_proc,
         'PROCURADORIA',     'CONTROLE_INTERNO', interval '2 days 18 hours', t2),
        (v_sl, v_proc, 'ANALISE_CONTROLE_INTERNO', 'AGUARDANDO_DECISAO_EXECUTIVA', 'CONCLUIR_ANALISE', u_ctrl,
         'CONTROLE_INTERNO', 'GABINETE',         interval '1 day 3 hours',   t3);

    PERFORM set_config('app.tenant_id', '', true);
END
$do$;
