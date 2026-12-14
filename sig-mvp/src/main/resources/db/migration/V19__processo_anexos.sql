-- =====================================================================
-- SIG | V19: Anexos de processo (Arvore do Processo)
--
-- processo_anexo guarda o arquivo (bytea) com seu hash SHA-256 calculado no servidor. Anexo e IMUTAVEL: o app so
-- insere e le (nunca altera nem apaga), como na trilha de auditoria; uma correcao e um novo anexo.
-- O RLS isola por municipio (ENABLE + FORCE + policy tenant_isolation, USING e WITH CHECK). A FK composta
-- (tenant_id, processo_id) impede um anexo apontar para o processo de outro municipio.
--
-- PRIVILEGIOS (sig_app): SELECT, INSERT. Sem UPDATE, DELETE nem TRUNCATE.
-- =====================================================================

CREATE TABLE processo_anexo (
    id                  uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           uuid          NOT NULL REFERENCES tenant (id),
    processo_id         uuid          NOT NULL,
    nome_arquivo        varchar(255)  NOT NULL,
    content_type        varchar(100)  NOT NULL,
    tamanho_bytes       bigint        NOT NULL,
    hash_sha256         char(64)      NOT NULL,
    dados_blob          bytea         NOT NULL,
    usuario_criacao_id  uuid,                                         -- nulo: carga do sistema
    usuario_criacao     varchar(254),                                 -- e-mail de quem enviou (para exibir sem juntar usuario)
    data_criacao        timestamptz   NOT NULL DEFAULT now(),

    CONSTRAINT fk_anexo_processo FOREIGN KEY (tenant_id, processo_id) REFERENCES processo (tenant_id, id),
    CONSTRAINT ck_anexo_tamanho  CHECK (tamanho_bytes > 0 AND tamanho_bytes = octet_length(dados_blob)),
    CONSTRAINT ck_anexo_hash     CHECK (hash_sha256 ~ '^[0-9a-f]{64}$')
);
CREATE INDEX ix_anexo_processo ON processo_anexo (tenant_id, processo_id, data_criacao);

ALTER TABLE processo_anexo ENABLE ROW LEVEL SECURITY;
ALTER TABLE processo_anexo FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON processo_anexo
    USING      (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        REVOKE ALL ON processo_anexo FROM sig_app;
        GRANT SELECT, INSERT ON processo_anexo TO sig_app;
    END IF;
END
$do$;
