-- =====================================================================
-- SIG - Sistema de Inteligencia Gerencial | Fase 1 (MVP)
-- V1: tenant, contrato, aditivo_contrato, comprovante_terceirizada,
--     folha_mensal_resumo (+ lrf_apuracao_mensal, necessaria ao alerta LRF)
-- Alvo: PostgreSQL 15+ (views com security_invoker). Multitenancy "Pool":
-- uma coluna tenant_id em toda tabela de negocio + Row-Level Security.
-- A aplicacao NAO deve conectar com superusuario nem com BYPASSRLS.
-- =====================================================================

-- ---------------------------------------------------------------------
-- Funcoes utilitarias
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_set_updated_at() RETURNS trigger AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

-- ---------------------------------------------------------------------
-- TENANT (prefeituras). Unica tabela sem tenant_id: ela e o proprio tenant.
-- Guarda os parametros legais que o PRD manda tornar configuraveis.
-- ---------------------------------------------------------------------
CREATE TABLE tenant (
    id                          uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    nome                        varchar(200) NOT NULL,
    cnpj                        char(14)     NOT NULL,
    codigo_ibge                 char(7),
    uf                          char(2)      NOT NULL,
    subdominio                  varchar(63)  NOT NULL,
    ativo                       boolean      NOT NULL DEFAULT true,

    -- LRF: limite do Executivo (art. 20, III, b) e regua de alerta (% DO LIMITE)
    lrf_limite_pessoal_pct      numeric(5,2) NOT NULL DEFAULT 54.00,
    lrf_alerta_pct              numeric(5,2) NOT NULL DEFAULT 90.00,   -- 90% de 54% = 48,6% da RCL
    lrf_prudencial_pct          numeric(5,2) NOT NULL DEFAULT 95.00,   -- 95% de 54% = 51,3% da RCL

    -- Lei 14.133/21, art. 125: 25% (50% p/ reforma de edificio ou equipamento)
    aditivo_limite_geral_pct    numeric(5,2) NOT NULL DEFAULT 25.00,
    aditivo_limite_reforma_pct  numeric(5,2) NOT NULL DEFAULT 50.00,

    -- Contratos antigos sem clausula de condicao de pagamento operam em ALERTA
    modo_bloqueio_pagamento     varchar(10)  NOT NULL DEFAULT 'ALERTA',
    config                      jsonb        NOT NULL DEFAULT '{}'::jsonb,  -- white-label, feature flags

    created_at                  timestamptz  NOT NULL DEFAULT now(),
    updated_at                  timestamptz  NOT NULL DEFAULT now(),
    created_by                  varchar(100) NOT NULL DEFAULT 'sistema',
    updated_by                  varchar(100) NOT NULL DEFAULT 'sistema',
    version                     bigint       NOT NULL DEFAULT 0,

    CONSTRAINT uq_tenant_cnpj       UNIQUE (cnpj),
    CONSTRAINT uq_tenant_subdominio UNIQUE (subdominio),
    CONSTRAINT ck_tenant_modo       CHECK (modo_bloqueio_pagamento IN ('ALERTA', 'BLOQUEIO')),
    CONSTRAINT ck_tenant_lrf        CHECK (lrf_limite_pessoal_pct BETWEEN 0 AND 100
                                       AND lrf_alerta_pct <= lrf_prudencial_pct
                                       AND lrf_prudencial_pct <= 100),
    CONSTRAINT ck_tenant_aditivo    CHECK (aditivo_limite_geral_pct > 0 AND aditivo_limite_reforma_pct > 0)
);

-- ---------------------------------------------------------------------
-- CONTRATO
-- valor_atual, acrescimo_acumulado, supressao_acumulada e vigencia_fim_atual
-- sao MANTIDOS PELA TRIGGER de aditivo_contrato (fonte unica da regra).
-- ---------------------------------------------------------------------
CREATE TABLE contrato (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),

    numero                  varchar(30)   NOT NULL,
    ano                     smallint      NOT NULL,
    processo_numero         varchar(40),
    modalidade              varchar(40)   NOT NULL,
    objeto                  text          NOT NULL,
    tipo_objeto             varchar(40)   NOT NULL,
    mao_de_obra_dedicada    boolean       NOT NULL DEFAULT false,  -- liga o bloqueio (art. 121, par. 3)

    secretaria_codigo       varchar(20)   NOT NULL,
    secretaria_nome         varchar(150)  NOT NULL,
    fornecedor_cnpj         varchar(14)   NOT NULL,
    fornecedor_razao_social varchar(200)  NOT NULL,

    valor_inicial           numeric(15,2) NOT NULL,
    valor_atual             numeric(15,2) NOT NULL,
    acrescimo_acumulado     numeric(15,2) NOT NULL DEFAULT 0,
    supressao_acumulada     numeric(15,2) NOT NULL DEFAULT 0,
    limite_acrescimo_pct    numeric(5,2)  NOT NULL,  -- congelado na assinatura a partir do tenant/tipo

    data_assinatura         date          NOT NULL,
    vigencia_inicio         date          NOT NULL,
    vigencia_fim_original   date          NOT NULL,
    vigencia_fim_atual      date          NOT NULL,
    vigencia_maxima_legal   date,                   -- art. 106 (5 anos) / art. 107 (ate 10 anos)

    status                  varchar(20)   NOT NULL DEFAULT 'VIGENTE',
    gestor_usuario          varchar(100),
    fiscal_usuario          varchar(100),
    pncp_id                 varchar(60),

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_contrato_numero      UNIQUE (tenant_id, numero, ano),
    -- alvo de FKs compostas: garante que filho e pai pertencem ao MESMO tenant
    CONSTRAINT uq_contrato_tenant_id   UNIQUE (tenant_id, id),
    CONSTRAINT ck_contrato_modalidade  CHECK (modalidade IN ('PREGAO', 'CONCORRENCIA', 'CONCURSO', 'LEILAO',
                                               'DIALOGO_COMPETITIVO', 'DISPENSA', 'INEXIGIBILIDADE',
                                               'ADESAO_ATA_REGISTRO_PRECOS')),
    CONSTRAINT ck_contrato_tipo        CHECK (tipo_objeto IN ('SERVICO_CONTINUO', 'SERVICO_NAO_CONTINUO', 'OBRA',
                                               'COMPRA', 'REFORMA_EDIFICIO_EQUIPAMENTO')),
    CONSTRAINT ck_contrato_status      CHECK (status IN ('RASCUNHO', 'VIGENTE', 'SUSPENSO', 'ENCERRADO', 'RESCINDIDO')),
    CONSTRAINT ck_contrato_valores     CHECK (valor_inicial > 0 AND valor_atual >= 0
                                          AND acrescimo_acumulado >= 0 AND supressao_acumulada >= 0),
    CONSTRAINT ck_contrato_limite_pct  CHECK (limite_acrescimo_pct > 0 AND limite_acrescimo_pct <= 100),
    -- invariante no proprio dado: nenhum caminho (nem SQL manual) estoura o limite de acrescimo
    CONSTRAINT ck_contrato_limite_acr  CHECK (acrescimo_acumulado <= round(valor_inicial * limite_acrescimo_pct / 100, 2)),
    CONSTRAINT ck_contrato_vigencia    CHECK (vigencia_fim_original >= vigencia_inicio
                                          AND vigencia_fim_atual   >= vigencia_fim_original),
    CONSTRAINT ck_contrato_vig_maxima  CHECK (vigencia_maxima_legal IS NULL
                                          OR vigencia_fim_atual <= vigencia_maxima_legal)
);

-- Regua de vencimento (90/60/30 dias): so contratos vigentes, por tenant
CREATE INDEX ix_contrato_vencimento ON contrato (tenant_id, vigencia_fim_atual) WHERE status = 'VIGENTE';
CREATE INDEX ix_contrato_secretaria ON contrato (tenant_id, secretaria_codigo, status);
CREATE INDEX ix_contrato_fornecedor ON contrato (tenant_id, fornecedor_cnpj);

-- ---------------------------------------------------------------------
-- ADITIVO_CONTRATO
-- Apenas ACRESCIMO consome o limite do art. 125. SUPRESSAO e PRORROGACAO
-- tem controle proprio; REEQUILIBRIO e apenas registrado (sem efeito automatico).
-- ---------------------------------------------------------------------
CREATE TABLE aditivo_contrato (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    contrato_id             uuid          NOT NULL,

    numero_aditivo          smallint      NOT NULL,
    tipo                    varchar(20)   NOT NULL,
    status                  varchar(20)   NOT NULL DEFAULT 'RASCUNHO',
    valor_variacao          numeric(15,2) NOT NULL DEFAULT 0,
    nova_vigencia_fim       date,
    vigencia_fim_anterior   date,                    -- preenchido pela trigger (permite cancelar)
    data_assinatura         date,
    data_publicacao_pncp    date,
    justificativa           text          NOT NULL,
    base_legal              varchar(120),

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT fk_aditivo_contrato  FOREIGN KEY (tenant_id, contrato_id) REFERENCES contrato (tenant_id, id),
    CONSTRAINT uq_aditivo_numero    UNIQUE (tenant_id, contrato_id, numero_aditivo),
    CONSTRAINT ck_aditivo_tipo      CHECK (tipo IN ('ACRESCIMO', 'SUPRESSAO', 'PRORROGACAO', 'REEQUILIBRIO')),
    CONSTRAINT ck_aditivo_status    CHECK (status IN ('RASCUNHO', 'VIGENTE', 'CANCELADO')),
    CONSTRAINT ck_aditivo_valor     CHECK (valor_variacao >= 0),
    CONSTRAINT ck_aditivo_tipo_val  CHECK (tipo = 'PRORROGACAO' OR valor_variacao > 0),
    CONSTRAINT ck_aditivo_prorrog   CHECK (tipo <> 'PRORROGACAO' OR nova_vigencia_fim IS NOT NULL)
);

CREATE INDEX ix_aditivo_contrato ON aditivo_contrato (tenant_id, contrato_id, status);

-- Trigger: valida e aplica o aditivo ao contrato quando ele fica VIGENTE.
-- Bloqueia a linha do contrato (FOR UPDATE) => seguro contra aditivos concorrentes.
CREATE OR REPLACE FUNCTION fn_aditivo_aplicar() RETURNS trigger AS $$
DECLARE
    c         contrato%ROWTYPE;
    aplicar   boolean := false;
    reverter  boolean := false;
BEGIN
    IF TG_OP = 'INSERT' THEN
        aplicar := (NEW.status = 'VIGENTE');
    ELSE
        IF OLD.status = 'CANCELADO' AND NEW.status <> 'CANCELADO' THEN
            RAISE EXCEPTION 'Aditivo cancelado nao pode ser reaberto' USING ERRCODE = 'check_violation';
        END IF;
        IF OLD.status = 'VIGENTE' AND NEW.status = 'VIGENTE'
           AND (NEW.tipo <> OLD.tipo OR NEW.valor_variacao <> OLD.valor_variacao
                OR NEW.nova_vigencia_fim IS DISTINCT FROM OLD.nova_vigencia_fim) THEN
            RAISE EXCEPTION 'Aditivo vigente e imutavel; cancele e registre outro' USING ERRCODE = 'check_violation';
        END IF;
        aplicar  := (NEW.status = 'VIGENTE'   AND OLD.status <> 'VIGENTE');
        reverter := (NEW.status = 'CANCELADO' AND OLD.status =  'VIGENTE');
    END IF;

    IF NOT (aplicar OR reverter) THEN
        RETURN NEW;
    END IF;

    SELECT * INTO c FROM contrato
     WHERE id = NEW.contrato_id AND tenant_id = NEW.tenant_id
       FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Contrato % inexistente para este tenant', NEW.contrato_id
            USING ERRCODE = 'foreign_key_violation';
    END IF;

    IF aplicar THEN
        IF NEW.tipo = 'ACRESCIMO' THEN
            IF c.acrescimo_acumulado + NEW.valor_variacao
               > round(c.valor_inicial * c.limite_acrescimo_pct / 100, 2) THEN
                RAISE EXCEPTION 'Aditivo excede o limite de acrescimo de % %% do valor inicial (Lei 14.133/21, art. 125)',
                    c.limite_acrescimo_pct USING ERRCODE = 'check_violation';
            END IF;
            UPDATE contrato
               SET acrescimo_acumulado = acrescimo_acumulado + NEW.valor_variacao,
                   valor_atual         = valor_atual         + NEW.valor_variacao
             WHERE id = c.id;
        ELSIF NEW.tipo = 'SUPRESSAO' THEN
            IF NEW.valor_variacao > c.valor_atual THEN
                RAISE EXCEPTION 'Supressao maior que o valor atual do contrato' USING ERRCODE = 'check_violation';
            END IF;
            UPDATE contrato
               SET supressao_acumulada = supressao_acumulada + NEW.valor_variacao,
                   valor_atual         = valor_atual         - NEW.valor_variacao
             WHERE id = c.id;
        ELSIF NEW.tipo = 'PRORROGACAO' THEN
            IF NEW.nova_vigencia_fim <= c.vigencia_fim_atual THEN
                RAISE EXCEPTION 'A nova vigencia (%) deve ser posterior a atual (%)',
                    NEW.nova_vigencia_fim, c.vigencia_fim_atual USING ERRCODE = 'check_violation';
            END IF;
            IF c.vigencia_maxima_legal IS NOT NULL AND NEW.nova_vigencia_fim > c.vigencia_maxima_legal THEN
                RAISE EXCEPTION 'Prorrogacao ultrapassa a vigencia maxima legal (%) (Lei 14.133/21, arts. 106 e 107)',
                    c.vigencia_maxima_legal USING ERRCODE = 'check_violation';
            END IF;
            NEW.vigencia_fim_anterior := c.vigencia_fim_atual;
            UPDATE contrato SET vigencia_fim_atual = NEW.nova_vigencia_fim WHERE id = c.id;
        END IF;  -- REEQUILIBRIO: so registro
    ELSE  -- reverter (VIGENTE -> CANCELADO)
        IF NEW.tipo = 'ACRESCIMO' THEN
            UPDATE contrato
               SET acrescimo_acumulado = acrescimo_acumulado - NEW.valor_variacao,
                   valor_atual         = valor_atual         - NEW.valor_variacao
             WHERE id = c.id;
        ELSIF NEW.tipo = 'SUPRESSAO' THEN
            UPDATE contrato
               SET supressao_acumulada = supressao_acumulada - NEW.valor_variacao,
                   valor_atual         = valor_atual         + NEW.valor_variacao
             WHERE id = c.id;
        ELSIF NEW.tipo = 'PRORROGACAO' THEN
            IF c.vigencia_fim_atual <> NEW.nova_vigencia_fim THEN
                RAISE EXCEPTION 'So e possivel cancelar a ultima prorrogacao do contrato'
                    USING ERRCODE = 'check_violation';
            END IF;
            UPDATE contrato SET vigencia_fim_atual = NEW.vigencia_fim_anterior WHERE id = c.id;
        END IF;
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_aditivo_aplicar
    BEFORE INSERT OR UPDATE ON aditivo_contrato
    FOR EACH ROW EXECUTE FUNCTION fn_aditivo_aplicar();

-- ---------------------------------------------------------------------
-- COMPROVANTE_TERCEIRIZADA
-- Uma linha por contrato x competencia x documento (GFIP, INSS, FGTS).
-- Um job mensal cria as 3 linhas PENDENTE para cada contrato com
-- mao_de_obra_dedicada. Nota fiscal so segue para liquidacao com as 3 VALIDADO.
-- Obs.: FGTS Digital e DCTFWeb/eSocial entram sob FGTS e INSS.
-- ---------------------------------------------------------------------
CREATE TABLE comprovante_terceirizada (
    id                   uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id            uuid          NOT NULL REFERENCES tenant (id),
    contrato_id          uuid          NOT NULL,

    competencia          date          NOT NULL,           -- sempre dia 1 do mes
    tipo_comprovante     varchar(10)   NOT NULL,
    status               varchar(15)   NOT NULL DEFAULT 'PENDENTE',

    numero_documento     varchar(60),
    valor_recolhido      numeric(15,2),
    qtd_colaboradores    integer,
    arquivo_uri          text,
    arquivo_nome         varchar(255),
    arquivo_hash_sha256  char(64),

    enviado_em           timestamptz,
    enviado_por          varchar(100),
    validado_em          timestamptz,
    validado_por         varchar(100),
    motivo_rejeicao      text,

    created_at           timestamptz   NOT NULL DEFAULT now(),
    updated_at           timestamptz   NOT NULL DEFAULT now(),
    created_by           varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by           varchar(100)  NOT NULL DEFAULT 'sistema',
    version              bigint        NOT NULL DEFAULT 0,

    CONSTRAINT fk_comprovante_contrato FOREIGN KEY (tenant_id, contrato_id) REFERENCES contrato (tenant_id, id),
    CONSTRAINT uq_comprovante          UNIQUE (tenant_id, contrato_id, competencia, tipo_comprovante),
    CONSTRAINT ck_comprovante_comp     CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_comprovante_tipo     CHECK (tipo_comprovante IN ('GFIP', 'INSS', 'FGTS')),
    CONSTRAINT ck_comprovante_status   CHECK (status IN ('PENDENTE', 'ENVIADO', 'VALIDADO', 'REJEITADO')),
    CONSTRAINT ck_comprovante_valores  CHECK ((valor_recolhido IS NULL OR valor_recolhido >= 0)
                                          AND (qtd_colaboradores IS NULL OR qtd_colaboradores >= 0)),
    CONSTRAINT ck_comprovante_validado CHECK (status <> 'VALIDADO'
                                          OR (validado_por IS NOT NULL AND validado_em IS NOT NULL
                                              AND arquivo_uri IS NOT NULL AND arquivo_hash_sha256 IS NOT NULL)),
    CONSTRAINT ck_comprovante_rejeitado CHECK (status <> 'REJEITADO' OR motivo_rejeicao IS NOT NULL)
);

CREATE INDEX ix_comprovante_competencia ON comprovante_terceirizada (tenant_id, competencia, status);
CREATE INDEX ix_comprovante_contrato    ON comprovante_terceirizada (tenant_id, contrato_id, competencia);

-- Regra de bloqueio de nota fiscal: liberada = 3 documentos VALIDADO.
-- Competencia sem linhas = nao gerada pelo job = tratada como BLOQUEADA pela aplicacao.
CREATE VIEW vw_competencia_pagamento WITH (security_invoker = true) AS
SELECT k.tenant_id,
       k.contrato_id,
       k.competencia,
       count(*) FILTER (WHERE k.status = 'VALIDADO')                      AS docs_validados,
       3                                                                   AS docs_exigidos,
       (count(*) FILTER (WHERE k.status = 'VALIDADO') = 3)                 AS liberada
  FROM comprovante_terceirizada k
  JOIN contrato c ON c.tenant_id = k.tenant_id AND c.id = k.contrato_id
 WHERE c.mao_de_obra_dedicada
 GROUP BY k.tenant_id, k.contrato_id, k.competencia;

-- ---------------------------------------------------------------------
-- FOLHA_MENSAL_RESUMO
-- Snapshot por competencia x versao x secretaria x vinculo (grao do drill-down
-- do Painel do Prefeito). Volume pequeno: ~ secretarias x vinculos x 12 linhas/ano.
-- Reprocessamento gera nova versao; nunca se altera snapshot FECHADA.
-- ---------------------------------------------------------------------
CREATE TABLE folha_mensal_resumo (
    id                  uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           uuid          NOT NULL REFERENCES tenant (id),

    competencia         date          NOT NULL,
    versao              smallint      NOT NULL DEFAULT 1,
    status              varchar(15)   NOT NULL DEFAULT 'PREVIA',
    secretaria_codigo   varchar(20)   NOT NULL,
    secretaria_nome     varchar(150)  NOT NULL,
    tipo_vinculo        varchar(30)   NOT NULL,

    qtd_servidores      integer       NOT NULL,
    total_bruto         numeric(15,2) NOT NULL,
    total_descontos     numeric(15,2) NOT NULL,
    total_liquido       numeric(15,2) NOT NULL,
    encargos_patronais  numeric(15,2) NOT NULL DEFAULT 0,

    origem_sistema      varchar(60)   NOT NULL,            -- rastreabilidade: de onde veio o dado
    carga_id            uuid          NOT NULL,
    carga_em            timestamptz   NOT NULL,

    created_at          timestamptz   NOT NULL DEFAULT now(),
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    created_by          varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by          varchar(100)  NOT NULL DEFAULT 'sistema',
    version             bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_folha_grao     UNIQUE (tenant_id, competencia, versao, secretaria_codigo, tipo_vinculo),
    CONSTRAINT ck_folha_comp     CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_folha_status   CHECK (status IN ('PREVIA', 'CONSOLIDADA', 'FECHADA')),
    CONSTRAINT ck_folha_vinculo  CHECK (tipo_vinculo IN ('EFETIVO', 'COMISSIONADO', 'CONTRATADO', 'ELETIVO',
                                                         'ESTAGIARIO', 'INATIVO', 'PENSIONISTA')),
    CONSTRAINT ck_folha_valores  CHECK (qtd_servidores >= 0 AND total_bruto >= 0 AND total_descontos >= 0
                                    AND encargos_patronais >= 0),
    CONSTRAINT ck_folha_liquido  CHECK (total_liquido = total_bruto - total_descontos)
);

CREATE INDEX ix_folha_competencia ON folha_mensal_resumo (tenant_id, competencia DESC, versao DESC);

-- Ultima versao de cada competencia (o que o Painel consome)
CREATE VIEW vw_folha_vigente WITH (security_invoker = true) AS
SELECT DISTINCT ON (tenant_id, competencia, secretaria_codigo, tipo_vinculo) *
  FROM folha_mensal_resumo
 ORDER BY tenant_id, competencia, secretaria_codigo, tipo_vinculo, versao DESC;

-- ---------------------------------------------------------------------
-- LRF_APURACAO_MENSAL (complemento): sem RCL de 12 meses nao existe o
-- gauge de 54%. Despesa de pessoal inclui, por lei, a terceirizacao que
-- substitui servidores (LRF art. 18, par. 1o): alimentar com cuidado.
-- ---------------------------------------------------------------------
CREATE TABLE lrf_apuracao_mensal (
    id                      uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id               uuid          NOT NULL REFERENCES tenant (id),
    competencia             date          NOT NULL,
    rcl_12m                 numeric(15,2) NOT NULL,
    despesa_pessoal_12m     numeric(15,2) NOT NULL,
    percentual_pessoal      numeric(6,2)  GENERATED ALWAYS AS (round(despesa_pessoal_12m / rcl_12m * 100, 2)) STORED,
    fonte                   varchar(60)   NOT NULL,

    created_at              timestamptz   NOT NULL DEFAULT now(),
    updated_at              timestamptz   NOT NULL DEFAULT now(),
    created_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by              varchar(100)  NOT NULL DEFAULT 'sistema',
    version                 bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_lrf_competencia UNIQUE (tenant_id, competencia),
    CONSTRAINT ck_lrf_comp        CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_lrf_valores     CHECK (rcl_12m > 0 AND despesa_pessoal_12m >= 0)
);

-- ---------------------------------------------------------------------
-- Triggers de updated_at e Row-Level Security (segunda barreira de isolamento)
-- O app define o tenant por transacao:  SELECT set_config('app.tenant_id', '<uuid>', true);
-- Sem a variavel, NENHUMA linha e visivel (falha fechada).
-- ---------------------------------------------------------------------
DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['tenant', 'contrato', 'aditivo_contrato', 'comprovante_terceirizada',
                             'folha_mensal_resumo', 'lrf_apuracao_mensal']
    LOOP
        EXECUTE format('CREATE TRIGGER trg_%s_updated_at BEFORE UPDATE ON %I
                        FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at()', t, t);
    END LOOP;

    FOREACH t IN ARRAY ARRAY['contrato', 'aditivo_contrato', 'comprovante_terceirizada',
                             'folha_mensal_resumo', 'lrf_apuracao_mensal']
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
