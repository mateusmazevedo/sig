-- =====================================================================
-- SIG | V6: Pilar 3 (Processo Eletronico), Fase A: fundacao do motor de workflow
--
--   fluxo_transicao        as ARESTAS permitidas do fluxo (padrao do SIG: tenant_id NULL; o municipio pode
--                          sobrescrever o fluxo de um tipo com as proprias arestas)
--   processo               o processo, com status_atual, mesa_atual e o relogio da mesa
--   processo_movimentacao  historico APPEND-ONLY: cada passagem de mesa, com o tempo gasto nela
--
-- A MAQUINA DE ESTADOS MORA NO BANCO. Ninguem (nem um bug da aplicacao) muda o status de um processo por um
-- caminho que nao existe em fluxo_transicao: a trigger fn_processo_guarda recusa a mudanca (SQLSTATE 23514).
-- Quando a transicao e valida, a PROPRIA trigger grava o historico e reinicia o relogio da mesa.
--
-- Como a aplicacao pede uma transicao: UPDATE processo SET status_atual = <novo>, acao_pendente = <acao>,
-- ator_pendente = <usuario>. A trigger consome (zera) acao_pendente/ator_pendente, entao cada mudanca de
-- status exige uma acao nova.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. FLUXO_TRANSICAO (tenant_id NULL = fluxo padrao do SIG)
-- ---------------------------------------------------------------------
CREATE TABLE fluxo_transicao (
    id             uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      uuid         REFERENCES tenant (id),            -- NULL = padrao do SIG
    tipo           varchar(40)  NOT NULL,                          -- ex.: ADITIVO
    status_atual   varchar(40)  NOT NULL,
    acao           varchar(40)  NOT NULL,                          -- o que a pessoa faz na mesa
    proximo_status varchar(40)  NOT NULL,
    condicao       jsonb,                                          -- avaliada pelo Java (o banco so garante que a aresta EXISTE)
    papel_exigido  varchar(30),                                    -- papel de quem executa (conferido no service)
    mesa_destino   varchar(60),                                    -- mesa que recebe o processo; NULL = mantem a atual
    sla_horas      int,                                            -- prazo maximo em status_atual
    sla_horas_vip  int,

    created_at     timestamptz  NOT NULL DEFAULT now(),
    updated_at     timestamptz  NOT NULL DEFAULT now(),
    created_by     varchar(100) NOT NULL DEFAULT 'sistema',
    updated_by     varchar(100) NOT NULL DEFAULT 'sistema',
    version        bigint       NOT NULL DEFAULT 0,

    -- a aresta exata e unica; NULLS NOT DISTINCT faz o padrao (tenant NULL) tambem nao duplicar
    CONSTRAINT uq_fluxo_aresta UNIQUE NULLS NOT DISTINCT (tenant_id, tipo, status_atual, acao, proximo_status),
    CONSTRAINT ck_fluxo_destino_diferente CHECK (proximo_status <> status_atual),
    CONSTRAINT ck_fluxo_sla CHECK ((sla_horas IS NULL OR sla_horas > 0) AND (sla_horas_vip IS NULL OR sla_horas_vip > 0)),
    CONSTRAINT ck_fluxo_papel CHECK (papel_exigido IS NULL OR papel_exigido IN
        ('PREFEITO', 'SECRETARIO', 'GESTOR_CONTRATO', 'FISCAL', 'CONTROLE_INTERNO', 'FINANCEIRO',
         'TERCEIRIZADA', 'ADMIN_LOCAL', 'MASTER'))
);

CREATE INDEX ix_fluxo_busca ON fluxo_transicao (tenant_id, tipo, status_atual, acao);

-- ---------------------------------------------------------------------
-- 2. PROCESSO
-- ---------------------------------------------------------------------
CREATE TABLE processo (
    id                 uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id          uuid          NOT NULL REFERENCES tenant (id),

    numero             varchar(30)   NOT NULL,                     -- protocolo
    tipo               varchar(40)   NOT NULL,                     -- amarra o processo a um fluxo
    assunto            varchar(300)  NOT NULL,
    prioridade         varchar(10)   NOT NULL DEFAULT 'NORMAL',

    status_atual       varchar(40)   NOT NULL,
    mesa_atual         varchar(60)   NOT NULL,
    entrou_na_mesa_em  timestamptz   NOT NULL DEFAULT now(),       -- relogio da mesa: reiniciado pela trigger
    prazo_final        timestamptz,                                -- calculado pela trigger a partir do SLA do status

    versao_documento   int           NOT NULL DEFAULT 1,
    hash_documento     char(64),

    -- pedido de tramitacao (consumido pela trigger a cada mudanca de status)
    acao_pendente      varchar(40),
    ator_pendente      uuid,

    created_at         timestamptz   NOT NULL DEFAULT now(),
    updated_at         timestamptz   NOT NULL DEFAULT now(),
    created_by         varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by         varchar(100)  NOT NULL DEFAULT 'sistema',
    version            bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_processo_numero    UNIQUE (tenant_id, numero),
    CONSTRAINT uq_processo_tenant_id UNIQUE (tenant_id, id),       -- alvo da FK composta do historico
    CONSTRAINT ck_processo_prioridade CHECK (prioridade IN ('NORMAL', 'VIP')),
    CONSTRAINT ck_processo_versao CHECK (versao_documento >= 1),
    CONSTRAINT ck_processo_hash CHECK (hash_documento IS NULL OR hash_documento ~ '^[0-9a-f]{64}$')
);

CREATE INDEX ix_processo_mesa   ON processo (tenant_id, status_atual, entrou_na_mesa_em);
CREATE INDEX ix_processo_prazo  ON processo (tenant_id, prazo_final) WHERE prazo_final IS NOT NULL;

-- ---------------------------------------------------------------------
-- 3. PROCESSO_MOVIMENTACAO (append-only)
-- ---------------------------------------------------------------------
CREATE TABLE processo_movimentacao (
    id               uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id        uuid         NOT NULL REFERENCES tenant (id),
    processo_id      uuid         NOT NULL,
    de_status        varchar(40)  NOT NULL,
    para_status      varchar(40)  NOT NULL,
    acao             varchar(40)  NOT NULL,
    ator_usuario_id  uuid,
    mesa_anterior    varchar(60)  NOT NULL,
    mesa_nova        varchar(60)  NOT NULL,
    tempo_na_mesa    interval     NOT NULL,                        -- quanto o processo ficou em mesa_anterior
    criado_em        timestamptz  NOT NULL DEFAULT now(),

    CONSTRAINT fk_mov_processo FOREIGN KEY (tenant_id, processo_id) REFERENCES processo (tenant_id, id),
    CONSTRAINT ck_mov_tempo CHECK (tempo_na_mesa >= interval '0')
);

CREATE INDEX ix_mov_processo ON processo_movimentacao (tenant_id, processo_id, criado_em);

-- ---------------------------------------------------------------------
-- 4. FLUXO PADRAO DO SIG (tipo ADITIVO), semeado como funcao para poder ser repetido (testes, reset)
--    condicao: {"campo","op","valor"} avaliada pelo Java; aqui so ha a descricao da regra.
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_semear_fluxo_padrao() RETURNS void AS $$
    INSERT INTO fluxo_transicao
        (tenant_id, tipo, status_atual, acao, proximo_status, condicao, papel_exigido, mesa_destino, sla_horas, sla_horas_vip)
    VALUES
        (NULL, 'ADITIVO', 'ELABORACAO',                   'ENVIAR',          'PARECER_JURIDICO',             NULL,
         'GESTOR_CONTRATO', 'PROCURADORIA',    48, 24),
        (NULL, 'ADITIVO', 'PARECER_JURIDICO',             'EMITIR_PARECER',  'ANALISE_CONTROLE_INTERNO',
         '{"campo":"valor","op":">=","valor":500000}'::jsonb,                  NULL,               'CONTROLE_INTERNO', 72, 24),
        (NULL, 'ADITIVO', 'PARECER_JURIDICO',             'EMITIR_PARECER',  'AGUARDANDO_DECISAO_EXECUTIVA',
         '{"campo":"valor","op":"<","valor":500000}'::jsonb,                   NULL,               'GABINETE',         72, 24),
        (NULL, 'ADITIVO', 'ANALISE_CONTROLE_INTERNO',     'CONCLUIR_ANALISE','AGUARDANDO_DECISAO_EXECUTIVA', NULL,
         'CONTROLE_INTERNO', 'GABINETE',       72, 24),
        (NULL, 'ADITIVO', 'AGUARDANDO_DECISAO_EXECUTIVA', 'ENFILEIRAR',      'AGUARDANDO_ASSINATURA',
         '{"campo":"risco","op":"!=","valor":"VERMELHO"}'::jsonb,              'PREFEITO',         'GABINETE',         72, 24),
        (NULL, 'ADITIVO', 'AGUARDANDO_DECISAO_EXECUTIVA', 'DEVOLVER',        'ELABORACAO',                   NULL,
         'PREFEITO', 'GESTAO_CONTRATOS',       72, 24),
        (NULL, 'ADITIVO', 'AGUARDANDO_ASSINATURA',        'ASSINAR',         'ASSINADO',                     NULL,
         'PREFEITO', 'SISTEMA',                 4,  4),
        (NULL, 'ADITIVO', 'ASSINADO',                     'PUBLICAR',        'PUBLICADO',                    NULL,
         NULL,       'SISTEMA',                48, 24)
    ON CONFLICT ON CONSTRAINT uq_fluxo_aresta DO NOTHING;
$$ LANGUAGE sql;

SELECT fn_semear_fluxo_padrao();   -- antes de ligar o RLS: o padrao (tenant NULL) so entra por aqui, como dono

-- ---------------------------------------------------------------------
-- 5. TRIGGER DE GUARDA: so existe transicao que esta no fluxo
-- SECURITY DEFINER: o historico e gravado com os privilegios do DONO; a aplicacao (sig_app) nao tem INSERT
-- em processo_movimentacao, entao ninguem forja uma movimentacao por fora da trigger.
-- search_path fixo: evita que um objeto homonimo em outro schema seja usado no lugar das tabelas.
-- ---------------------------------------------------------------------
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

    -- fluxo efetivo: se o municipio tem arestas para este tipo, vale o dele; senao, o padrao (tenant NULL)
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

    -- auditoria automatica: quanto tempo ficou na mesa que esta deixando
    INSERT INTO processo_movimentacao
        (tenant_id, processo_id, de_status, para_status, acao, ator_usuario_id,
         mesa_anterior, mesa_nova, tempo_na_mesa, criado_em)
    VALUES
        (OLD.tenant_id, OLD.id, OLD.status_atual, NEW.status_atual, NEW.acao_pendente, NEW.ator_pendente,
         OLD.mesa_atual, v_mesa_nova, GREATEST(v_agora - OLD.entrou_na_mesa_em, interval '0'), v_agora);

    -- relogio da nova mesa e novo prazo (SLA do status de chegada; VIP tem o seu, se configurado)
    SELECT min(CASE WHEN NEW.prioridade = 'VIP' THEN COALESCE(f.sla_horas_vip, f.sla_horas) ELSE f.sla_horas END)
      INTO v_sla
      FROM fluxo_transicao f
     WHERE f.tenant_id IS NOT DISTINCT FROM v_fluxo_tenant
       AND f.tipo = OLD.tipo
       AND f.status_atual = NEW.status_atual;

    NEW.mesa_atual        := v_mesa_nova;
    NEW.entrou_na_mesa_em := v_agora;
    NEW.prazo_final       := CASE WHEN v_sla IS NULL THEN NULL ELSE v_agora + make_interval(hours => v_sla) END;
    NEW.acao_pendente     := NULL;     -- consumida: a proxima mudanca de status exige uma acao nova
    NEW.ator_pendente     := NULL;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_processo_guarda
    BEFORE UPDATE OF status_atual ON processo
    FOR EACH ROW EXECUTE FUNCTION fn_processo_guarda();

-- identidade do processo e imutavel (o tipo escolhe o fluxo; trocar o tipo contornaria a guarda)
CREATE OR REPLACE FUNCTION fn_processo_imutaveis() RETURNS trigger AS $$
BEGIN
    IF NEW.id IS DISTINCT FROM OLD.id OR NEW.tenant_id IS DISTINCT FROM OLD.tenant_id
       OR NEW.tipo IS DISTINCT FROM OLD.tipo OR NEW.numero IS DISTINCT FROM OLD.numero THEN
        RAISE EXCEPTION 'Processo: id, tenant, tipo e numero nao podem ser alterados' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_processo_imutaveis
    BEFORE UPDATE ON processo
    FOR EACH ROW EXECUTE FUNCTION fn_processo_imutaveis();

-- ---------------------------------------------------------------------
-- 6. HISTORICO IMUTAVEL: trigger (vale ate para o dono) + privilegios (sig_app so le)
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_historico_imutavel() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'processo_movimentacao e append-only: % nao e permitido', TG_OP USING ERRCODE = '42501';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_mov_imutavel
    BEFORE UPDATE OR DELETE ON processo_movimentacao
    FOR EACH ROW EXECUTE FUNCTION fn_historico_imutavel();

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE INSERT, UPDATE, DELETE, TRUNCATE ON processo_movimentacao FROM sig_app;   -- so a trigger (dono) escreve
        GRANT SELECT ON processo_movimentacao TO sig_app;
        REVOKE DELETE, TRUNCATE ON processo FROM sig_app;                                 -- processo nunca e apagado
        REVOKE DELETE, TRUNCATE ON fluxo_transicao FROM sig_app;
    END IF;
END
$do$;

-- ---------------------------------------------------------------------
-- 7. updated_at e ROW-LEVEL SECURITY
-- ---------------------------------------------------------------------
CREATE TRIGGER trg_fluxo_transicao_updated_at BEFORE UPDATE ON fluxo_transicao
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();
CREATE TRIGGER trg_processo_updated_at BEFORE UPDATE ON processo
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();

DO $do$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['processo', 'processo_movimentacao']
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

ALTER TABLE fluxo_transicao ENABLE ROW LEVEL SECURITY;
ALTER TABLE fluxo_transicao FORCE ROW LEVEL SECURITY;
-- todo municipio LE o padrao (tenant NULL) e o proprio fluxo...
CREATE POLICY fluxo_leitura ON fluxo_transicao FOR SELECT
    USING (tenant_id IS NULL OR tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);
-- ...mas so ESCREVE no proprio: o padrao do SIG nao e editavel pela aplicacao
CREATE POLICY fluxo_escrita ON fluxo_transicao FOR ALL
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);
-- o dono do esquema (Flyway, carga do padrao) mantem o fluxo padrao; a aplicacao nao e o dono
CREATE POLICY fluxo_dono ON fluxo_transicao FOR ALL TO CURRENT_USER USING (true) WITH CHECK (true);
