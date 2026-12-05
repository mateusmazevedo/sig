-- =====================================================================
-- SIG | V17: Divida Ativa / inadimplencia (Modulo 2.1) e Trilha de Auditoria (Modulo 2.6)
--
--  1. fiscal_receita_fonte.lancado_mes: quanto foi LANCADO (cobrado) no mes para a fonte. Com o arrecadado_mes
--     fecha o "Lancado vs. Arrecadado" (IPTU, ISS...). 0 = nao informado (a tela nao calcula inadimplencia).
--  2. divida_ativa: estoque da divida ativa AGREGADO por competencia x tributo x faixa de atraso x bairro.
--     Nada nominal (sem contribuinte, CPF/CNPJ ou imovel): o SIG mostra concentracao, nao cobra ninguem.
--  3. auditoria_log: trilha APPEND-ONLY de quem fez o que (despacho, assinatura, carga de arquivo, dossie).
--
-- Toda tabela nova: tenant_id obrigatorio, RLS ENABLE + FORCE e a policy tenant_isolation (USING + WITH CHECK).
--
-- PRIVILEGIOS (sig_app): divida_ativa SELECT, INSERT, UPDATE (upsert da carga por planilha; sem DELETE/TRUNCATE).
-- auditoria_log SELECT, INSERT apenas. Alem disso uma trigger recusa UPDATE e DELETE, que vale ate para o dono.
-- fiscal_receita_fonte ja tem INSERT/UPDATE (V15): a coluna nova nao precisa de grant.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. LANCADO x ARRECADADO
-- ---------------------------------------------------------------------
ALTER TABLE fiscal_receita_fonte ADD COLUMN lancado_mes numeric(15,2) NOT NULL DEFAULT 0;
ALTER TABLE fiscal_receita_fonte ADD CONSTRAINT ck_fiscal_receita_lancado CHECK (lancado_mes >= 0);

-- ---------------------------------------------------------------------
-- 2. DIVIDA ATIVA
-- ---------------------------------------------------------------------
CREATE TABLE divida_ativa (
    id              uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       uuid          NOT NULL REFERENCES tenant (id),
    competencia     date          NOT NULL,
    tributo         varchar(30)   NOT NULL,                       -- IPTU, ISS, ITBI, TAXAS, OUTROS...
    faixa_atraso    varchar(20)   NOT NULL,
    bairro          varchar(80)   NOT NULL,                       -- bairro/regiao
    qtd_inscricoes  int           NOT NULL,
    saldo_aberto    numeric(15,2) NOT NULL,                       -- estoque inscrito ainda a receber na competencia
    recuperado      numeric(15,2) NOT NULL DEFAULT 0,             -- recuperado (pago/parcelado) na competencia

    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    created_by      varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by      varchar(100)  NOT NULL DEFAULT 'sistema',
    version         bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_divida_ativa UNIQUE (tenant_id, competencia, tributo, faixa_atraso, bairro),
    CONSTRAINT ck_divida_ativa_comp   CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_divida_ativa_faixa  CHECK (faixa_atraso IN ('ATE_90_DIAS', '91_A_180_DIAS', '181_A_365_DIAS', 'ACIMA_365_DIAS')),
    CONSTRAINT ck_divida_ativa_valores CHECK (qtd_inscricoes >= 0 AND saldo_aberto >= 0 AND recuperado >= 0)
);
CREATE INDEX ix_divida_ativa_comp ON divida_ativa (tenant_id, competencia DESC);

-- ---------------------------------------------------------------------
-- 3. TRILHA DE AUDITORIA
-- ---------------------------------------------------------------------
CREATE TABLE auditoria_log (
    id             uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      uuid          NOT NULL REFERENCES tenant (id),
    acao           varchar(40)   NOT NULL,                        -- DESPACHO, ASSINATURA_LOTE_CRIADO, CARGA_ARQUIVO, DOSSIE_TCE...
    entidade       varchar(40)   NOT NULL,                        -- PROCESSO, ASSINATURA_LOTE, IMPORTACAO_CARGA, CONTRATO
    entidade_id    uuid,
    usuario_id     uuid,                                          -- nulo: acao do sistema (ex.: anti-gaveta)
    usuario_email  varchar(254),
    detalhe        varchar(500),
    data_hora      timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX ix_auditoria_entidade ON auditoria_log (tenant_id, entidade, entidade_id, data_hora);
CREATE INDEX ix_auditoria_recente  ON auditoria_log (tenant_id, data_hora DESC);

CREATE FUNCTION fn_auditoria_imutavel() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'auditoria_log e append-only: % nao e permitido', TG_OP USING ERRCODE = '42501';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_auditoria_imutavel
    BEFORE UPDATE OR DELETE ON auditoria_log
    FOR EACH ROW EXECUTE FUNCTION fn_auditoria_imutavel();

-- ---------------------------------------------------------------------
-- 4. RLS (ENABLE + FORCE + policy) nas duas tabelas
-- ---------------------------------------------------------------------
CREATE TRIGGER trg_divida_ativa_updated_at BEFORE UPDATE ON divida_ativa
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();

DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['divida_ativa', 'auditoria_log']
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

-- ---------------------------------------------------------------------
-- 5. A CARGA ACEITA O MODULO NOVO
-- ---------------------------------------------------------------------
ALTER TABLE importacao_carga DROP CONSTRAINT ck_carga_modulo;
ALTER TABLE importacao_carga ADD CONSTRAINT ck_carga_modulo
    CHECK (modulo IN ('FOLHA', 'EXECUCAO', 'ARRECADACAO', 'CAIXA', 'MINIMOS', 'DIVIDA_ATIVA'));

-- ---------------------------------------------------------------------
-- 6. PRIVILEGIOS (sig_app)
-- ---------------------------------------------------------------------
DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON divida_ativa, auditoria_log FROM sig_app;
        GRANT SELECT, INSERT, UPDATE ON divida_ativa TO sig_app;
        GRANT SELECT, INSERT ON auditoria_log TO sig_app;
    END IF;
END
$do$;

-- ---------------------------------------------------------------------
-- 7. DADOS DE DEMONSTRACAO (so com dados_teste=true e com os municipios da V4)
--    Lancado do mes (IPTU, ISS, ITBI) na competencia mais recente de fiscal_receita_fonte + divida ativa.
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    alvo record;
    comp date;
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V17: dados de teste desligados (dados_teste=${dados_teste}); nada foi inserido.';
        RETURN;
    END IF;

    FOR alvo IN
        SELECT * FROM (VALUES ('00000000-0000-4000-8000-000000a370b1'::uuid, 1.0::numeric),
                              ('00000000-0000-4000-8000-000000a370c1'::uuid, 1.6::numeric)) AS m(tenant, escala)
        WHERE EXISTS (SELECT 1 FROM tenant WHERE id = m.tenant)
    LOOP
        PERFORM set_config('app.tenant_id', alvo.tenant::text, true);

        SELECT max(competencia) INTO comp FROM fiscal_receita_fonte WHERE tenant_id = alvo.tenant;
        IF comp IS NULL THEN
            CONTINUE;
        END IF;

        UPDATE fiscal_receita_fonte f SET lancado_mes = round(f.meta_mes * v.fator, -4)
          FROM (VALUES ('IPTU', 1.35), ('ISS', 1.12), ('ITBI', 1.08)) AS v(fonte, fator)
         WHERE f.tenant_id = alvo.tenant AND f.competencia = comp AND f.fonte = v.fonte;

        INSERT INTO divida_ativa (tenant_id, competencia, tributo, faixa_atraso, bairro, qtd_inscricoes, saldo_aberto, recuperado)
        SELECT alvo.tenant, comp, t.tributo, f.faixa, b.bairro,
               greatest(1, round(x.saldo / t.ticket)::int), x.saldo, round(x.saldo * f.rec, -2)
          FROM (VALUES ('IPTU', 52000000, 2400), ('ISS', 21000000, 9800), ('ITBI', 3000000, 6500),
                       ('TAXAS', 6500000, 700)) AS t(tributo, base, ticket)
         CROSS JOIN (VALUES ('ATE_90_DIAS', 0.30, 0.060), ('91_A_180_DIAS', 0.24, 0.045),
                            ('181_A_365_DIAS', 0.25, 0.030), ('ACIMA_365_DIAS', 0.21, 0.012)) AS f(faixa, peso, rec)
         CROSS JOIN (VALUES ('Centro', 0.34), ('Jardim das Palmeiras', 0.22), ('Vila Nova', 0.17),
                            ('Distrito Industrial', 0.15), ('Zona Rural', 0.12)) AS b(bairro, peso)
         CROSS JOIN LATERAL (SELECT round(t.base * f.peso * b.peso * alvo.escala, -2) AS saldo) x;
    END LOOP;
END
$do$;
