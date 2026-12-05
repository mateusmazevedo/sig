-- =====================================================================
-- SIG | V5: dados de DEMONSTRACAO para o painel do prefeito (DESENVOLVIMENTO)
--
-- Da vida ao velocimetro da LRF e aos cards de risco de paralisacao dos municipios criados na V4:
--
--   Prefeitura de Rosario   LRF em 48,00%  -> Verde (abaixo do alerta de 48,6%)
--                           2 contratos de limpeza urbana vencendo em 30 e 90 dias
--   Prefeitura de Sao Luis  LRF em 53,20%  -> Laranja (limite prudencial: entre 51,3% e 54%)
--                           3 contratos vencendo em 15 (asfalto), 45 (merenda) e 60 dias (tecnologia)
--
-- TODOS OS DADOS SAO FICTICIOS: valores, numeros de contrato, empresas e CNPJs foram inventados.
-- Os CNPJs tem digitos verificadores invalidos DE PROPOSITO (nao pertencem a nenhuma empresa real).
--
-- TRAVA DE SEGURANCA: igual a V4. So insere quando o placeholder Flyway ${dados_teste} vale 'true'
-- (padrao em desenvolvimento; SIG_DADOS_TESTE=false em qualquer ambiente real). Tambem nao faz nada se os
-- municipios da V4 nao existirem (V4 rodou com dados_teste=false e este valor foi mudado depois).
--
-- DATAS RELATIVAS: o vencimento dos contratos e contado a partir do dia em que a migracao roda (data de
-- Brasilia), para que cada contrato caia na faixa certa do painel: a contagem e inclusiva e cumulativa
-- (ate 30, ate 60, ate 90 dias). Com o passar dos dias os contratos "andam" para faixas mais proximas
-- (o de 90 dias vira 89, 88...); para refazer o cenario, derrube o volume (docker compose down -v).
--
-- Contratos entram direto (sem aditivos): valor_atual = valor_inicial e vigencia_fim_atual = original.
-- O RLS (FORCE) vale ate para o dono das tabelas: app.tenant_id e definido por municipio na transacao.
-- =====================================================================
DO $do$
DECLARE
    v_ros  constant uuid := '00000000-0000-4000-8000-000000a370b1';   -- Rosario (V4)
    v_sl   constant uuid := '00000000-0000-4000-8000-000000a370c1';   -- Sao Luis (V4)
    hoje   constant date := (now() AT TIME ZONE 'America/Sao_Paulo')::date;
    -- ultimo mes fechado: a apuracao e sempre no dia 1o (ck_lrf_comp)
    comp   constant date := (date_trunc('month', hoje) - interval '1 month')::date;
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V5: dados de teste desligados (dados_teste=${dados_teste}); nada foi inserido.';
        RETURN;
    END IF;
    IF (SELECT count(*) FROM tenant WHERE id IN (v_ros, v_sl)) <> 2 THEN
        RAISE NOTICE 'V5: municipios de teste da V4 nao existem; nada foi inserido.';
        RETURN;
    END IF;

    -- -----------------------------------------------------------------
    -- ROSARIO: LRF 48,00% e limpeza urbana
    -- -----------------------------------------------------------------
    PERFORM set_config('app.tenant_id', v_ros::text, true);

    INSERT INTO lrf_apuracao_mensal (tenant_id, competencia, rcl_12m, despesa_pessoal_12m, fonte)
    VALUES (v_ros, comp, 148320000.00, 71193600.00, 'DEMONSTRACAO (V5)');     -- 71.193.600 / 148.320.000 = 48,00%

    INSERT INTO contrato (
        tenant_id, numero, ano, processo_numero, modalidade, objeto, tipo_objeto, mao_de_obra_dedicada,
        secretaria_codigo, secretaria_nome, fornecedor_cnpj, fornecedor_razao_social,
        valor_inicial, valor_atual, limite_acrescimo_pct,
        data_assinatura, vigencia_inicio, vigencia_fim_original, vigencia_fim_atual, status)
    VALUES
        (v_ros, '021', 2024, '0412/2024', 'PREGAO',
         'Prestação de serviços de coleta de resíduos sólidos urbanos e destinação final, com fornecimento de mão de obra, veículos e equipamentos.',
         'SERVICO_CONTINUO', true,
         'SEMAU', 'Secretaria Municipal de Meio Ambiente e Serviços Urbanos', '99000000000101', 'Ambiental Itapecuru Serviços Urbanos Ltda.',
         4860000.00, 4860000.00, 25.00,
         hoje + 30 - interval '12 months' - interval '5 days',
         hoje + 30 - interval '12 months',
         hoje + 30, hoje + 30, 'VIGENTE'),
        (v_ros, '034', 2023, '0187/2023', 'CONCORRENCIA',
         'Prestação de serviços de varrição, capina, roçagem e limpeza de vias, praças e canais de drenagem.',
         'SERVICO_CONTINUO', true,
         'SEMAU', 'Secretaria Municipal de Meio Ambiente e Serviços Urbanos', '99000000000102', 'Limpa Mearim Conservação e Serviços Ltda.',
         2340000.00, 2340000.00, 25.00,
         hoje + 90 - interval '24 months' - interval '7 days',
         hoje + 90 - interval '24 months',
         hoje + 90, hoje + 90, 'VIGENTE');

    -- -----------------------------------------------------------------
    -- SAO LUIS: LRF 53,20% (limite prudencial) e tres contratos vencendo
    -- -----------------------------------------------------------------
    PERFORM set_config('app.tenant_id', v_sl::text, true);

    INSERT INTO lrf_apuracao_mensal (tenant_id, competencia, rcl_12m, despesa_pessoal_12m, fonte)
    VALUES (v_sl, comp, 3850000000.00, 2048200000.00, 'DEMONSTRACAO (V5)');   -- 2.048.200.000 / 3.850.000.000 = 53,20%

    INSERT INTO contrato (
        tenant_id, numero, ano, processo_numero, modalidade, objeto, tipo_objeto, mao_de_obra_dedicada,
        secretaria_codigo, secretaria_nome, fornecedor_cnpj, fornecedor_razao_social,
        valor_inicial, valor_atual, limite_acrescimo_pct,
        data_assinatura, vigencia_inicio, vigencia_fim_original, vigencia_fim_atual, status)
    VALUES
        (v_sl, '087', 2024, '2310/2024', 'CONCORRENCIA',
         'Execução de obras de pavimentação asfáltica e recapeamento de vias urbanas, com drenagem e sinalização viária.',
         'OBRA', false,
         'SEMOSP', 'Secretaria Municipal de Obras e Serviços Públicos', '99000000000201', 'Pavimentadora Baía de São Marcos Engenharia Ltda.',
         38500000.00, 38500000.00, 25.00,
         hoje + 15 - interval '18 months' - interval '10 days',
         hoje + 15 - interval '18 months',
         hoje + 15, hoje + 15, 'VIGENTE'),
        (v_sl, '112', 2025, '3098/2025', 'PREGAO',
         'Fornecimento parcelado de gêneros alimentícios para a alimentação escolar da rede municipal de ensino.',
         'COMPRA', false,
         'SEMED', 'Secretaria Municipal de Educação', '99000000000202', 'Distribuidora Ilha do Amor Alimentos Ltda.',
         12800000.00, 12800000.00, 25.00,
         hoje + 45 - interval '12 months' - interval '4 days',
         hoje + 45 - interval '12 months',
         hoje + 45, hoje + 45, 'VIGENTE'),
        (v_sl, '056', 2025, '1745/2025', 'PREGAO',
         'Licenciamento de sistema de gestão pública, com suporte técnico, manutenção e hospedagem em nuvem.',
         'SERVICO_CONTINUO', false,
         'SEMAD', 'Secretaria Municipal de Administração', '99000000000203', 'Tecnologia Reviver Sistemas Ltda.',
         4200000.00, 4200000.00, 25.00,
         hoje + 60 - interval '12 months' - interval '3 days',
         hoje + 60 - interval '12 months',
         hoje + 60, hoje + 60, 'VIGENTE');

    PERFORM set_config('app.tenant_id', '', true);
END
$do$;
