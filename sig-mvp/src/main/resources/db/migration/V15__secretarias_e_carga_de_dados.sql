-- =====================================================================
-- SIG | V15: Secretarias (hierarquia) e carga de dados por planilha
--
--  1. secretaria: cadastro por municipio (codigo + nome). PREFEITO enxerga todas; SECRETARIO e GESTOR_CONTRATO
--     atuam so na propria (o vinculo fica em usuario.secretaria_id e vai no JWT).
--  2. Vinculo com os registros: usuario, contrato, fiscal_execucao_secretaria e fiscal_folha_secretaria ganham
--     secretaria_id (FK composta com tenant_id: uma secretaria de outro municipio nao pode ser referenciada).
--     As duas tabelas fiscais passam a ter UMA linha por (competencia, secretaria_id) e perdem a coluna de nome.
--  3. importacao_carga: trilha de cada planilha importada (quem, quando, hash do arquivo, quantas linhas).
--
-- PRIVILEGIOS (sig_app): a carga passa a gravar em fiscal_receita_fonte, fiscal_execucao_secretaria e
-- fiscal_folha_secretaria (INSERT + UPDATE, para o upsert; sem DELETE). As demais tabelas fiscais seguem so de
-- leitura. secretaria: SELECT, INSERT, UPDATE. importacao_carga: SELECT, INSERT (trilha imutavel).
--
-- BACKFILL: as secretarias nascem dos dados que ja existem (contratos e linhas fiscais). Como o RLS vale ate para
-- o dono, o app.tenant_id e definido por municipio na transacao.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. SECRETARIA
-- ---------------------------------------------------------------------
CREATE TABLE secretaria (
    id          uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   uuid          NOT NULL REFERENCES tenant (id),
    codigo      varchar(20)   NOT NULL,
    nome        varchar(150)  NOT NULL,
    ativo       boolean       NOT NULL DEFAULT true,

    created_at  timestamptz   NOT NULL DEFAULT now(),
    updated_at  timestamptz   NOT NULL DEFAULT now(),
    created_by  varchar(100)  NOT NULL DEFAULT 'sistema',
    updated_by  varchar(100)  NOT NULL DEFAULT 'sistema',
    version     bigint        NOT NULL DEFAULT 0,

    CONSTRAINT uq_secretaria_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_secretaria_codigo    UNIQUE (tenant_id, codigo),
    CONSTRAINT ck_secretaria_codigo    CHECK (codigo ~ '^[A-Za-z0-9_-]{1,20}$')
);
CREATE UNIQUE INDEX uq_secretaria_nome ON secretaria (tenant_id, lower(nome));

-- ---------------------------------------------------------------------
-- 2. COLUNAS secretaria_id (nulas por enquanto: o backfill preenche)
-- ---------------------------------------------------------------------
ALTER TABLE usuario                    ADD COLUMN secretaria_id uuid;
ALTER TABLE contrato                   ADD COLUMN secretaria_id uuid;
ALTER TABLE fiscal_execucao_secretaria ADD COLUMN secretaria_id uuid;
ALTER TABLE fiscal_folha_secretaria    ADD COLUMN secretaria_id uuid;

-- ---------------------------------------------------------------------
-- 3. RLS da secretaria (antes do backfill, que insere nela)
-- ---------------------------------------------------------------------
CREATE TRIGGER trg_secretaria_updated_at BEFORE UPDATE ON secretaria
    FOR EACH ROW EXECUTE FUNCTION fn_set_updated_at();
ALTER TABLE secretaria ENABLE ROW LEVEL SECURITY;
ALTER TABLE secretaria FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON secretaria
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- ---------------------------------------------------------------------
-- 4. BACKFILL por municipio
-- ---------------------------------------------------------------------
CREATE FUNCTION pg_temp.codigo_secretaria(p_nome text) RETURNS text LANGUAGE sql IMMUTABLE AS $f$
    SELECT CASE lower(p_nome)
               WHEN 'educação'                    THEN 'SEDUC'
               WHEN 'saúde'                       THEN 'SESAU'
               WHEN 'infraestrutura e obras'      THEN 'SEINFRA'
               WHEN 'administração e finanças'    THEN 'SEMAD'
               WHEN 'assistência social'          THEN 'SEMAS'
               WHEN 'segurança e trânsito'        THEN 'SEMUST'
               WHEN 'cultura, esporte e turismo'  THEN 'SECET'
               ELSE 'S' || upper(substr(md5(lower(p_nome)), 1, 7))
           END
$f$;

DO $do$
DECLARE
    t record;
BEGIN
    FOR t IN SELECT id FROM tenant LOOP
        PERFORM set_config('app.tenant_id', t.id::text, true);

        -- contratos: o codigo ja existe
        INSERT INTO secretaria (tenant_id, codigo, nome)
        SELECT DISTINCT ON (c.secretaria_codigo) t.id, c.secretaria_codigo, c.secretaria_nome
          FROM contrato c
         WHERE c.tenant_id = t.id
         ORDER BY c.secretaria_codigo, c.created_at
        ON CONFLICT DO NOTHING;

        -- linhas fiscais so tem o nome: codigo conhecido para as secretarias de demonstracao, senao derivado do nome
        INSERT INTO secretaria (tenant_id, codigo, nome)
        SELECT t.id,
               pg_temp.codigo_secretaria(n.nome),
               n.nome
          FROM (SELECT DISTINCT ON (lower(nome)) nome FROM (
                    SELECT secretaria AS nome FROM fiscal_execucao_secretaria WHERE tenant_id = t.id
                    UNION ALL
                    SELECT secretaria AS nome FROM fiscal_folha_secretaria WHERE tenant_id = t.id) x
                 ORDER BY lower(nome), nome) n
         WHERE NOT EXISTS (SELECT 1 FROM secretaria s WHERE s.tenant_id = t.id
                           AND (lower(s.nome) = lower(n.nome) OR s.codigo = pg_temp.codigo_secretaria(n.nome)))
        ON CONFLICT DO NOTHING;

        UPDATE contrato c SET secretaria_id = s.id
          FROM secretaria s
         WHERE c.tenant_id = t.id AND s.tenant_id = t.id AND s.codigo = c.secretaria_codigo;
        UPDATE fiscal_execucao_secretaria f SET secretaria_id = s.id
          FROM secretaria s
         WHERE f.tenant_id = t.id AND s.tenant_id = t.id
           AND (lower(s.nome) = lower(f.secretaria) OR s.codigo = pg_temp.codigo_secretaria(f.secretaria));
        UPDATE fiscal_folha_secretaria f SET secretaria_id = s.id
          FROM secretaria s
         WHERE f.tenant_id = t.id AND s.tenant_id = t.id
           AND (lower(s.nome) = lower(f.secretaria) OR s.codigo = pg_temp.codigo_secretaria(f.secretaria));
    END LOOP;
END
$do$;

-- ---------------------------------------------------------------------
-- 5. RESTRICOES: FK composta (tenant_id, secretaria_id) e uma linha por (competencia, secretaria_id)
-- ---------------------------------------------------------------------
ALTER TABLE usuario ADD CONSTRAINT fk_usuario_secretaria
    FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id);
ALTER TABLE contrato ADD CONSTRAINT fk_contrato_secretaria
    FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id);

ALTER TABLE fiscal_execucao_secretaria
    ALTER COLUMN secretaria_id SET NOT NULL,
    ADD CONSTRAINT fk_fiscal_execucao_secretaria FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id),
    DROP CONSTRAINT uq_fiscal_execucao,
    ADD CONSTRAINT uq_fiscal_execucao UNIQUE (tenant_id, competencia, secretaria_id),
    DROP COLUMN secretaria;

ALTER TABLE fiscal_folha_secretaria
    ALTER COLUMN secretaria_id SET NOT NULL,
    ADD CONSTRAINT fk_fiscal_folha_secretaria FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id),
    DROP CONSTRAINT uq_fiscal_folha_secretaria,
    ADD CONSTRAINT uq_fiscal_folha_secretaria UNIQUE (tenant_id, competencia, secretaria_id),
    DROP COLUMN secretaria;

CREATE INDEX ix_usuario_secretaria_id ON usuario (tenant_id, secretaria_id) WHERE secretaria_id IS NOT NULL;
CREATE INDEX ix_contrato_secretaria_id ON contrato (tenant_id, secretaria_id) WHERE secretaria_id IS NOT NULL;

-- ---------------------------------------------------------------------
-- 6. TRILHA DAS CARGAS
-- ---------------------------------------------------------------------
CREATE TABLE importacao_carga (
    id             uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id      uuid          NOT NULL REFERENCES tenant (id),
    modulo         varchar(20)   NOT NULL,
    competencia    date          NOT NULL,
    secretaria_id  uuid,                                   -- nulo quando a carga e do municipio inteiro (arrecadacao)
    arquivo_nome   varchar(255)  NOT NULL,
    arquivo_sha256 char(64)      NOT NULL,
    total_linhas   int           NOT NULL,
    importadas     int           NOT NULL,
    com_erro       int           NOT NULL,
    usuario        varchar(254)  NOT NULL,
    criado_em      timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT fk_carga_secretaria FOREIGN KEY (tenant_id, secretaria_id) REFERENCES secretaria (tenant_id, id),
    CONSTRAINT ck_carga_modulo CHECK (modulo IN ('FOLHA', 'EXECUCAO', 'ARRECADACAO')),
    CONSTRAINT ck_carga_comp   CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_carga_contagem CHECK (total_linhas >= 0 AND importadas >= 0 AND com_erro >= 0
                                        AND importadas + com_erro <= total_linhas)
);
CREATE INDEX ix_carga_tenant ON importacao_carga (tenant_id, criado_em DESC);

ALTER TABLE importacao_carga ENABLE ROW LEVEL SECURITY;
ALTER TABLE importacao_carga FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON importacao_carga
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- ---------------------------------------------------------------------
-- 7. PRIVILEGIOS (sig_app)
-- ---------------------------------------------------------------------
DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON secretaria, importacao_carga FROM sig_app;
        GRANT SELECT, INSERT, UPDATE ON secretaria TO sig_app;
        GRANT SELECT, INSERT ON importacao_carga TO sig_app;
        -- carga por planilha: upsert, nunca DELETE
        GRANT INSERT, UPDATE ON fiscal_receita_fonte, fiscal_execucao_secretaria, fiscal_folha_secretaria TO sig_app;
    END IF;
END
$do$;
