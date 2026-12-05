-- =====================================================================
-- SIG | V14: modulos fiscais (Arrecadacao & Caixa, Execucao Orcamentaria, Folha de Pagamento)
--
-- Dados AGREGADOS por competencia (mes), sem nenhum dado nominal de servidor ou fornecedor:
--   Arrecadacao & Caixa   fiscal_receita_fonte, fiscal_caixa_saldo, fiscal_caixa_obrigacao
--   Execucao Orcamentaria fiscal_execucao_secretaria, fiscal_minimo_constitucional
--   Folha de Pagamento    fiscal_folha_secretaria, fiscal_folha_vinculo
-- O percentual de pessoal sobre a RCL NAO e duplicado aqui: a Folha le a apuracao da LRF (lrf_apuracao_mensal).
--
-- Toda tabela: tenant_id obrigatorio, RLS com FORCE (vale ate para o dono) e a policy tenant_isolation.
-- competencia = 1o dia do mes (ck_*_comp), como na LRF.
--
-- PRIVILEGIOS (sig_app): SOMENTE LEITURA. Quem carrega estes dados e a integracao com o sistema contabil/folha
-- (papel dono, sig_owner), nunca a API: o app nao tem INSERT, UPDATE, DELETE nem TRUNCATE. Quando existir
-- ingestao pela aplicacao, conceda INSERT/UPDATE numa migracao propria.
--
-- DADOS DE DEMONSTRACAO: so quando o placeholder Flyway ${dados_teste} vale 'true' (igual V4/V5); Rosario recebe
-- a base e Sao Luis a mesma estrutura em escala maior. Valores ficticios.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. TABELAS
-- ---------------------------------------------------------------------
CREATE TABLE fiscal_receita_fonte (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    fonte                   varchar(80)   NOT NULL,
    previsao_anual          numeric(15,2) NOT NULL,
    meta_mes                numeric(15,2) NOT NULL,
    arrecadado_mes          numeric(15,2) NOT NULL,
    acumulado               numeric(15,2) NOT NULL,          -- janeiro ate a competencia
    acumulado_ano_anterior  numeric(15,2) NOT NULL,          -- mesmo periodo do ano anterior

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_fiscal_receita UNIQUE (tenant_id, competencia, fonte),
    CONSTRAINT ck_fiscal_receita_comp CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_fiscal_receita_valores CHECK (previsao_anual >= 0 AND meta_mes >= 0 AND arrecadado_mes >= 0
                                                AND acumulado >= 0 AND acumulado_ano_anterior >= 0)
);

CREATE TABLE fiscal_caixa_saldo (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    origem                  varchar(120)  NOT NULL,
    vinculado               boolean       NOT NULL,          -- so pode ser gasto na finalidade (saude, educacao, convenio)
    saldo                   numeric(15,2) NOT NULL,

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_fiscal_caixa_saldo UNIQUE (tenant_id, competencia, origem),
    CONSTRAINT ck_fiscal_caixa_saldo_comp CHECK (extract(day FROM competencia) = 1)
);

CREATE TABLE fiscal_caixa_obrigacao (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    obrigacoes_a_pagar      numeric(15,2) NOT NULL,          -- restos a pagar + liquidadas a pagar

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_fiscal_caixa_obrigacao UNIQUE (tenant_id, competencia),
    CONSTRAINT ck_fiscal_caixa_obrigacao_comp CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_fiscal_caixa_obrigacao_valor CHECK (obrigacoes_a_pagar >= 0)
);

CREATE TABLE fiscal_execucao_secretaria (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    secretaria              varchar(120)  NOT NULL,
    dotacao_atualizada      numeric(15,2) NOT NULL,
    empenhado               numeric(15,2) NOT NULL,
    liquidado               numeric(15,2) NOT NULL,
    pago                    numeric(15,2) NOT NULL,

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_fiscal_execucao UNIQUE (tenant_id, competencia, secretaria),
    CONSTRAINT ck_fiscal_execucao_comp CHECK (extract(day FROM competencia) = 1),
    -- estagios da despesa: cada um e parte do anterior
    CONSTRAINT ck_fiscal_execucao_estagios CHECK (pago >= 0 AND liquidado >= pago AND empenhado >= liquidado
                                                  AND dotacao_atualizada >= empenhado)
);

CREATE TABLE fiscal_minimo_constitucional (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    area                    varchar(120)  NOT NULL,
    fundamento              varchar(80)   NOT NULL,
    minimo_pct              numeric(5,2)  NOT NULL,
    aplicado_pct            numeric(5,2)  NOT NULL,

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_fiscal_minimo UNIQUE (tenant_id, competencia, area),
    CONSTRAINT ck_fiscal_minimo_comp CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_fiscal_minimo_pct CHECK (minimo_pct BETWEEN 0 AND 100 AND aplicado_pct BETWEEN 0 AND 100)
);

CREATE TABLE fiscal_folha_secretaria (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    secretaria              varchar(120)  NOT NULL,
    servidores              int           NOT NULL,
    bruto                   numeric(15,2) NOT NULL,
    encargos                numeric(15,2) NOT NULL,
    liquido                 numeric(15,2) NOT NULL,
    bruto_mes_anterior      numeric(15,2) NOT NULL,

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_fiscal_folha_secretaria UNIQUE (tenant_id, competencia, secretaria),
    CONSTRAINT ck_fiscal_folha_secretaria_comp CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_fiscal_folha_secretaria_valores CHECK (servidores >= 0 AND bruto >= 0 AND encargos >= 0
                                                         AND liquido >= 0 AND liquido <= bruto AND bruto_mes_anterior >= 0)
);

CREATE TABLE fiscal_folha_vinculo (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    vinculo                 varchar(80)   NOT NULL,
    servidores              int           NOT NULL,
    bruto                   numeric(15,2) NOT NULL,

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_fiscal_folha_vinculo UNIQUE (tenant_id, competencia, vinculo),
    CONSTRAINT ck_fiscal_folha_vinculo_comp CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_fiscal_folha_vinculo_valores CHECK (servidores >= 0 AND bruto >= 0)
);

-- ---------------------------------------------------------------------
-- 2. TRIGGERS de updated_at, RLS (FORCE) e policy de isolamento
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['fiscal_receita_fonte', 'fiscal_caixa_saldo', 'fiscal_caixa_obrigacao',
                             'fiscal_execucao_secretaria', 'fiscal_minimo_constitucional',
                             'fiscal_folha_secretaria', 'fiscal_folha_vinculo']
    LOOP
        EXECUTE format('CREATE TRIGGER trg_%s_updated_at BEFORE UPDATE ON %I
                            FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at()', t, t);
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I
                 USING      (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)
                 WITH CHECK (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)', t);
    END LOOP;
END
$do$;

-- ---------------------------------------------------------------------
-- 3. PRIVILEGIOS (sig_app): so leitura. REVOKE ALL antes, por causa dos ALTER DEFAULT PRIVILEGES do init.
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    t text;
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        FOREACH t IN ARRAY ARRAY['fiscal_receita_fonte', 'fiscal_caixa_saldo', 'fiscal_caixa_obrigacao',
                                 'fiscal_execucao_secretaria', 'fiscal_minimo_constitucional',
                                 'fiscal_folha_secretaria', 'fiscal_folha_vinculo']
        LOOP
            EXECUTE format('REVOKE ALL ON %I FROM sig_app', t);
            EXECUTE format('GRANT SELECT ON %I TO sig_app', t);
        END LOOP;
    END IF;
END
$do$;

-- ---------------------------------------------------------------------
-- 4. DADOS DE DEMONSTRACAO (so com dados_teste=true e com os municipios da V4)
--    Rosario = base; Sao Luis = mesma estrutura em escala 1,6 (valores arredondados a R$ 10 mil).
--    Competencia = ultimo mes fechado, como na V5.
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    hoje   constant date := (now() AT TIME ZONE 'America/Sao_Paulo')::date;
    comp   constant date := (date_trunc('month', hoje) - interval '1 month')::date;
    alvo   record;
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V14: dados de teste desligados (dados_teste=${dados_teste}); nada foi inserido.';
        RETURN;
    END IF;
    IF (SELECT count(*) FROM tenant WHERE id IN ('00000000-0000-4000-8000-000000a370b1',
                                                 '00000000-0000-4000-8000-000000a370c1')) <> 2 THEN
        RAISE NOTICE 'V14: municipios de teste da V4 nao existem; nada foi inserido.';
        RETURN;
    END IF;

    FOR alvo IN
        SELECT * FROM (VALUES ('00000000-0000-4000-8000-000000a370b1'::uuid, 1.0::numeric),
                              ('00000000-0000-4000-8000-000000a370c1'::uuid, 1.6::numeric)) AS m(tenant, escala)
    LOOP
        PERFORM set_config('app.tenant_id', alvo.tenant::text, true);

        INSERT INTO fiscal_receita_fonte (tenant_id, competencia, fonte, previsao_anual, meta_mes, arrecadado_mes,
                                          acumulado, acumulado_ano_anterior)
        SELECT alvo.tenant, comp, v.fonte,
               round(v.previsao * alvo.escala, -4), round(v.meta * alvo.escala, -4), round(v.mes * alvo.escala, -4),
               round(v.acum * alvo.escala, -4), round(v.anterior * alvo.escala, -4)
          FROM (VALUES
            ('ICMS (cota-parte)',      210000000, 17500000, 17620000, 189540000, 176910000),
            ('FUNDEB',                 175000000, 14580000, 15040000, 158310000, 149820000),
            ('ISS',                    142000000, 11830000, 12910000, 128420000, 119640000),
            ('FPM',                     96000000,  8000000,  8410000,  86930000,  82240000),
            ('Transferências do SUS',   88000000,  7330000,  7190000,  79120000,  74010000),
            ('IPTU',                    38500000,  3210000,  1940000,  36230000,  33080000),
            ('ITBI',                    21000000,  1750000,  1680000,  18310000,  19540000),
            ('Demais receitas',         31500000,  2630000,  2420000,  27240000,  26070000)
          ) AS v(fonte, previsao, meta, mes, acum, anterior);

        INSERT INTO fiscal_caixa_saldo (tenant_id, competencia, origem, vinculado, saldo)
        SELECT alvo.tenant, comp, v.origem, v.vinculado, round(v.saldo * alvo.escala, -4)
          FROM (VALUES
            ('Recursos ordinários (livres)',          false, 61420000),
            ('Educação (MDE e FUNDEB)',               true,  31480000),
            ('Saúde (ASPS e SUS)',                    true,  22790000),
            ('Convênios e transferências voluntárias', true,   9660000)
          ) AS v(origem, vinculado, saldo);

        INSERT INTO fiscal_caixa_obrigacao (tenant_id, competencia, obrigacoes_a_pagar)
        VALUES (alvo.tenant, comp, round(38250000 * alvo.escala, -4));

        INSERT INTO fiscal_execucao_secretaria (tenant_id, competencia, secretaria, dotacao_atualizada, empenhado,
                                                liquidado, pago)
        SELECT alvo.tenant, comp, v.secretaria,
               round(v.dotacao * alvo.escala, -4), round(v.empenhado * alvo.escala, -4),
               round(v.liquidado * alvo.escala, -4), round(v.pago * alvo.escala, -4)
          FROM (VALUES
            ('Educação',                    198400000, 183900000, 171200000, 168300000),
            ('Saúde',                       176800000, 164100000, 152700000, 148900000),
            ('Infraestrutura e Obras',       94600000,  71300000,  58900000,  52400000),
            ('Administração e Finanças',     61200000,  57800000,  55100000,  54600000),
            ('Assistência Social',           38900000,  33400000,  31000000,  30200000),
            ('Segurança e Trânsito',         27300000,  22900000,  20800000,  20100000),
            ('Cultura, Esporte e Turismo',   18700000,  11200000,   8400000,   7300000)
          ) AS v(secretaria, dotacao, empenhado, liquidado, pago);

        INSERT INTO fiscal_minimo_constitucional (tenant_id, competencia, area, fundamento, minimo_pct, aplicado_pct)
        VALUES (alvo.tenant, comp, 'Manutenção e desenvolvimento do ensino', 'CF, art. 212', 25, 27.4),
               (alvo.tenant, comp, 'Ações e serviços públicos de saúde', 'LC 141/2012, art. 7º', 15, 16.1);

        INSERT INTO fiscal_folha_secretaria (tenant_id, competencia, secretaria, servidores, bruto, encargos,
                                             liquido, bruto_mes_anterior)
        SELECT alvo.tenant, comp, v.secretaria, round(v.servidores * alvo.escala)::int,
               round(v.bruto * alvo.escala, -4), round(v.encargos * alvo.escala, -4),
               round(v.liquido * alvo.escala, -4), round(v.anterior * alvo.escala, -4)
          FROM (VALUES
            ('Educação',                    6214, 14820000, 3260000, 11540000, 14760000),
            ('Saúde',                       4388, 11930000, 2630000,  9310000, 11410000),
            ('Infraestrutura e Obras',      1452,  3070000,  675000,  2410000,  3090000),
            ('Administração e Finanças',    1187,  3540000,  780000,  2760000,  3520000),
            ('Assistência Social',           902,  1980000,  436000,  1550000,  1970000),
            ('Segurança e Trânsito',         733,  1860000,  409000,  1460000,  1850000),
            ('Cultura, Esporte e Turismo',   318,   690000,  152000,   540000,   700000)
          ) AS v(secretaria, servidores, bruto, encargos, liquido, anterior);

        INSERT INTO fiscal_folha_vinculo (tenant_id, competencia, vinculo, servidores, bruto)
        SELECT alvo.tenant, comp, v.vinculo, round(v.servidores * alvo.escala)::int, round(v.bruto * alvo.escala, -4)
          FROM (VALUES
            ('Efetivos',                     9870, 22110000),
            ('Comissionados',                1340,  4920000),
            ('Contratados (temporários)',    2129,  5460000),
            ('Aposentados e pensionistas',   1855,  5400000)
          ) AS v(vinculo, servidores, bruto);
    END LOOP;
END
$do$;
