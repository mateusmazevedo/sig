-- =====================================================================
-- SIG | V20: Folha por servidor (detalhe de salario, encargos, deducoes e gratificacoes)
--
-- folha_servidor: um registro por servidor e competencia. So o CPF MASCARADO fica no banco (minimizacao LGPD):
-- o CPF completo nunca e gravado, nem nos logs.
-- folha_servidor_rubrica: cada linha do contracheque (provento, gratificacao, desconto ou encargo patronal).
-- Os totais do servidor (bruto, deducoes, encargos e liquido) sao derivados das rubricas na carga e conferidos
-- pelo banco (ck_servidor_liquido: liquido = bruto - deducoes).
--
-- Acesso restrito: quem le e o Prefeito e o Controle Interno (conferido na aplicacao; o RLS isola o municipio).
-- A carga e substituicao da competencia: DELETE + INSERT numa transacao, nunca UPDATE parcial.
-- =====================================================================

CREATE TABLE folha_servidor (
    id                  uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           uuid          NOT NULL REFERENCES tenant (id),
    competencia         date          NOT NULL,
    matricula           varchar(30)   NOT NULL,
    nome                varchar(120)  NOT NULL,
    cpf_mascarado       varchar(14)   NOT NULL,
    secretaria          varchar(120)  NOT NULL,
    vinculo             varchar(80)   NOT NULL,
    cargo               varchar(120),
    bruto               numeric(15,2) NOT NULL,
    encargos_patronais  numeric(15,2) NOT NULL,
    deducoes            numeric(15,2) NOT NULL,
    liquido             numeric(15,2) NOT NULL,
    criado_em           timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT uq_servidor_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uq_servidor_competencia UNIQUE (tenant_id, competencia, matricula),
    CONSTRAINT ck_servidor_comp CHECK (extract(day FROM competencia) = 1),
    CONSTRAINT ck_servidor_cpf CHECK (cpf_mascarado ~ '^\*\*\*\.[0-9]{3}\.[0-9]{3}-\*\*$'),
    CONSTRAINT ck_servidor_valores CHECK (bruto >= 0 AND encargos_patronais >= 0 AND deducoes >= 0 AND liquido >= 0),
    CONSTRAINT ck_servidor_liquido CHECK (liquido = bruto - deducoes)
);
CREATE INDEX ix_servidor_comp ON folha_servidor (tenant_id, competencia, secretaria, nome);

CREATE TABLE folha_servidor_rubrica (
    id                  uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           uuid          NOT NULL REFERENCES tenant (id),
    servidor_id         uuid          NOT NULL,
    tipo                varchar(15)   NOT NULL,
    codigo              varchar(20),
    descricao           varchar(120)  NOT NULL,
    valor               numeric(15,2) NOT NULL,

    CONSTRAINT fk_rubrica_servidor FOREIGN KEY (tenant_id, servidor_id) REFERENCES folha_servidor (tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT ck_rubrica_tipo CHECK (tipo IN ('PROVENTO', 'GRATIFICACAO', 'DEDUCAO', 'ENCARGO')),
    CONSTRAINT ck_rubrica_valor CHECK (valor >= 0)
);
CREATE INDEX ix_rubrica_servidor ON folha_servidor_rubrica (tenant_id, servidor_id);

ALTER TABLE folha_servidor ENABLE ROW LEVEL SECURITY;
ALTER TABLE folha_servidor FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON folha_servidor
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE folha_servidor_rubrica ENABLE ROW LEVEL SECURITY;
ALTER TABLE folha_servidor_rubrica FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON folha_servidor_rubrica
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON folha_servidor, folha_servidor_rubrica FROM sig_app;
        GRANT SELECT, INSERT, DELETE ON folha_servidor, folha_servidor_rubrica TO sig_app;
    END IF;
END
$do$;
