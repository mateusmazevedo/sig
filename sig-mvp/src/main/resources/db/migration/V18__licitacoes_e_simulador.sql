-- =====================================================================
-- SIG | V18: Ciclo de Compras (Lei 14.133/2021) e Simulador de Cenarios Orcamentarios
--
--  1. licitacao: uma compra em andamento (ou concluida). etapa_atual segue a fase preparatoria e externa da Lei
--     14.133: DFD -> ETP -> TERMO_REFERENCIA -> PARECER_JURIDICO -> EDITAL -> JULGAMENTO -> HOMOLOGACAO.
--     situacao: EM_ANDAMENTO, CONCLUIDA (homologada) ou CANCELADA. Liga-se ao processo (a tramitacao) e, depois da
--     homologacao, ao contrato resultante, por FK composta (tenant_id, id): nunca aponta para outro municipio.
--  2. licitacao_etapa: o historico de cada etapa (entrada e saida). E dele que saem o tempo medio por etapa e os
--     gargalos. No maximo UMA etapa aberta (saiu_em nulo) por licitacao.
--  3. simulacao_cenario: premissas que o prefeito testou no simulador, com o resultado resumido. O SIMULADOR em si
--     nunca grava nada: so "salvar cenario" insere aqui, e nenhuma tabela real e alterada por ele.
--
-- Toda tabela nova: tenant_id obrigatorio, RLS ENABLE + FORCE e a policy tenant_isolation (USING + WITH CHECK).
-- PRIVILEGIOS (sig_app): licitacao e licitacao_etapa SELECT, INSERT, UPDATE (avancar etapa); simulacao_cenario
-- SELECT, INSERT (cenario salvo nao se edita). Nenhuma tem DELETE nem TRUNCATE para o sig_app.
-- =====================================================================

CREATE TABLE licitacao (
    id               uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id        uuid           NOT NULL REFERENCES tenant (id),
    numero           varchar(30)    NOT NULL,
    objeto           varchar(300)   NOT NULL,
    modalidade       varchar(30)    NOT NULL,
    etapa_atual      varchar(30)    NOT NULL DEFAULT 'DFD',
    situacao         varchar(20)    NOT NULL DEFAULT 'EM_ANDAMENTO',
    valor_estimado   numeric(15,2)  NOT NULL,
    valor_homologado numeric(15,2),
    secretaria_id    uuid,
    processo_id      uuid,                                    -- tramitacao interna da compra
    contrato_id      uuid,                                    -- contrato gerado (depois da homologacao)

    created_at       timestamptz    NOT NULL DEFAULT now(),
    updated_at       timestamptz    NOT NULL DEFAULT now(),
    created_by       varchar(100)   NOT NULL DEFAULT 'sistema',
    updated_by       varchar(100)   NOT NULL DEFAULT 'sistema',
    version          bigint         NOT NULL DEFAULT 0,

    CONSTRAINT uq_licitacao_numero    UNIQUE (tenant_id, numero),
    CONSTRAINT uq_licitacao_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_licitacao_secretaria FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id),
    CONSTRAINT fk_licitacao_processo   FOREIGN KEY (tenant_id, processo_id)   REFERENCES processo (tenant_id, id),
    CONSTRAINT fk_licitacao_contrato   FOREIGN KEY (tenant_id, contrato_id)   REFERENCES contrato (tenant_id, id),
    CONSTRAINT ck_licitacao_modalidade CHECK (modalidade IN
        ('PREGAO', 'CONCORRENCIA', 'CONCURSO', 'LEILAO', 'DIALOGO_COMPETITIVO', 'DISPENSA', 'INEXIGIBILIDADE')),
    CONSTRAINT ck_licitacao_etapa CHECK (etapa_atual IN
        ('DFD', 'ETP', 'TERMO_REFERENCIA', 'PARECER_JURIDICO', 'EDITAL', 'JULGAMENTO', 'HOMOLOGACAO')),
    CONSTRAINT ck_licitacao_situacao CHECK (situacao IN ('EM_ANDAMENTO', 'CONCLUIDA', 'CANCELADA')),
    CONSTRAINT ck_licitacao_valores CHECK (valor_estimado >= 0 AND (valor_homologado IS NULL OR valor_homologado >= 0)),
    CONSTRAINT ck_licitacao_contrato CHECK (contrato_id IS NULL OR situacao = 'CONCLUIDA')
);
CREATE INDEX ix_licitacao_andamento ON licitacao (tenant_id, situacao, etapa_atual);
CREATE INDEX ix_licitacao_processo  ON licitacao (tenant_id, processo_id) WHERE processo_id IS NOT NULL;
CREATE INDEX ix_licitacao_contrato  ON licitacao (tenant_id, contrato_id) WHERE contrato_id IS NOT NULL;

CREATE TABLE licitacao_etapa (
    id            uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     uuid         NOT NULL REFERENCES tenant (id),
    licitacao_id  uuid         NOT NULL,
    etapa         varchar(30)  NOT NULL,
    entrou_em     timestamptz  NOT NULL DEFAULT now(),
    saiu_em       timestamptz,
    responsavel   varchar(254),

    CONSTRAINT fk_licitacao_etapa FOREIGN KEY (tenant_id, licitacao_id) REFERENCES licitacao (tenant_id, id),
    CONSTRAINT ck_licitacao_etapa_nome CHECK (etapa IN
        ('DFD', 'ETP', 'TERMO_REFERENCIA', 'PARECER_JURIDICO', 'EDITAL', 'JULGAMENTO', 'HOMOLOGACAO')),
    CONSTRAINT ck_licitacao_etapa_tempo CHECK (saiu_em IS NULL OR saiu_em >= entrou_em)
);
CREATE UNIQUE INDEX uq_licitacao_etapa_aberta ON licitacao_etapa (tenant_id, licitacao_id) WHERE saiu_em IS NULL;
CREATE INDEX ix_licitacao_etapa_licitacao ON licitacao_etapa (tenant_id, licitacao_id, entrou_em);

CREATE TABLE simulacao_cenario (
    id            uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     uuid          NOT NULL REFERENCES tenant (id),
    nome          varchar(120)  NOT NULL,
    premissas     jsonb         NOT NULL,
    resultado     jsonb         NOT NULL,                      -- resumo do que o simulador respondeu na hora de salvar
    criado_por    varchar(254),
    criado_em     timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX ix_simulacao_cenario ON simulacao_cenario (tenant_id, criado_em DESC);

CREATE TRIGGER trg_licitacao_updated_at BEFORE UPDATE ON licitacao
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();

DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['licitacao', 'licitacao_etapa', 'simulacao_cenario']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %I
                 USING      (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)
                 WITH CHECK (tenant_id = NULLIF(current_setting(''app.tenant_id'', true), '''')::uuid)', t);
    END LOOP;

    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON licitacao, licitacao_etapa, simulacao_cenario FROM sig_app;
        GRANT SELECT, INSERT, UPDATE ON licitacao, licitacao_etapa TO sig_app;
        GRANT SELECT, INSERT ON simulacao_cenario TO sig_app;
    END IF;
END
$do$;

-- ---------------------------------------------------------------------
-- DADOS DE DEMONSTRACAO (so com dados_teste=true e com os municipios da V4)
--   Cada compra recebe o historico das etapas que ja passou (duracao varia por compra) e a etapa atual ha N dias.
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    alvo   record;
    c      record;
    ordem  text[] := ARRAY['DFD', 'ETP', 'TERMO_REFERENCIA', 'PARECER_JURIDICO', 'EDITAL', 'JULGAMENTO', 'HOMOLOGACAO'];
    base   int[]  := ARRAY[4, 9, 8, 6, 8, 9, 4];       -- dias tipicos de cada etapa
    idx    int;
    i      int;
    lic    uuid;
    inicio timestamptz;
    dur    int;
    agora  timestamptz := now();
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V18: dados de teste desligados (dados_teste=${dados_teste}); nada foi inserido.';
        RETURN;
    END IF;

    FOR alvo IN
        SELECT * FROM (VALUES ('00000000-0000-4000-8000-000000a370b1'::uuid, 1.0::numeric),
                              ('00000000-0000-4000-8000-000000a370c1'::uuid, 1.6::numeric)) AS m(tenant, escala)
        WHERE EXISTS (SELECT 1 FROM tenant WHERE id = m.tenant)
    LOOP
        PERFORM set_config('app.tenant_id', alvo.tenant::text, true);

        FOR c IN
            SELECT * FROM (VALUES
                ('PE-2026/014', 'Aquisição de merenda escolar', 'PREGAO', 'JULGAMENTO', 'EM_ANDAMENTO', 1850000, 3),
                ('PE-2026/019', 'Reforma da UBS Vila Nova', 'CONCORRENCIA', 'PARECER_JURIDICO', 'EM_ANDAMENTO', 2400000, 26),
                ('PE-2026/021', 'Serviços de limpeza urbana', 'PREGAO', 'EDITAL', 'EM_ANDAMENTO', 3100000, 6),
                ('DL-2026/007', 'Locação de veículos leves', 'DISPENSA', 'ETP', 'EM_ANDAMENTO', 310000, 18),
                ('CC-2026/003', 'Pavimentação de estradas vicinais', 'CONCORRENCIA', 'TERMO_REFERENCIA', 'EM_ANDAMENTO', 5400000, 5),
                ('PE-2026/025', 'Medicamentos da atenção básica', 'PREGAO', 'DFD', 'EM_ANDAMENTO', 980000, 2),
                ('PE-2026/011', 'Uniformes escolares', 'PREGAO', 'HOMOLOGACAO', 'EM_ANDAMENTO', 640000, 9),
                ('PE-2026/002', 'Software de gestão tributária', 'PREGAO', 'HOMOLOGACAO', 'CONCLUIDA', 540000, 0),
                ('PE-2026/005', 'Combustíveis para a frota', 'PREGAO', 'HOMOLOGACAO', 'CONCLUIDA', 1200000, 0)
            ) AS x(numero, objeto, modalidade, etapa, situacao, valor, dias_na_etapa)
        LOOP
            idx := array_position(ordem, c.etapa);
            INSERT INTO licitacao (tenant_id, numero, objeto, modalidade, etapa_atual, situacao, valor_estimado, valor_homologado)
            VALUES (alvo.tenant, c.numero, c.objeto, c.modalidade, c.etapa, c.situacao,
                    round(c.valor * alvo.escala, -3),
                    CASE WHEN c.situacao = 'CONCLUIDA' THEN round(c.valor * alvo.escala * 0.93, -3) END)
            RETURNING id INTO lic;

            -- historico: etapas anteriores com duracao variando de 70% a 130% do tipico; a atual ha N dias
            -- (concluida: a ultima tambem fecha). O inicio de tudo e calculado de tras para frente.
            inicio := CASE WHEN c.situacao = 'CONCLUIDA' THEN agora - interval '12 days'
                           ELSE agora - make_interval(days => c.dias_na_etapa) END;
            FOR i IN REVERSE (idx - 1)..1 LOOP
                dur := greatest(1, round(base[i] * (0.7 + ((length(c.numero) * i + c.dias_na_etapa) % 7) / 11.0))::int);
                INSERT INTO licitacao_etapa (tenant_id, licitacao_id, etapa, entrou_em, saiu_em)
                VALUES (alvo.tenant, lic, ordem[i], inicio - make_interval(days => dur), inicio);
                inicio := inicio - make_interval(days => dur);
            END LOOP;
            IF c.situacao = 'CONCLUIDA' THEN
                INSERT INTO licitacao_etapa (tenant_id, licitacao_id, etapa, entrou_em, saiu_em)
                VALUES (alvo.tenant, lic, c.etapa, agora - interval '12 days', agora - interval '8 days');
            ELSE
                INSERT INTO licitacao_etapa (tenant_id, licitacao_id, etapa, entrou_em)
                VALUES (alvo.tenant, lic, c.etapa, agora - make_interval(days => c.dias_na_etapa));
            END IF;
        END LOOP;
    END LOOP;
END
$do$;
