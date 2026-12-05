-- =====================================================================
-- SIG | V16: carga por planilha de Caixa e Minimos constitucionais
--
-- A carga (ImportacaoPlanilhaService) passa a gravar tambem em fiscal_caixa_saldo, fiscal_caixa_obrigacao e
-- fiscal_minimo_constitucional: INSERT + UPDATE (upsert), nunca DELETE nem TRUNCATE. Sobram so de leitura
-- (sem ingestao por planilha) fiscal_folha_vinculo.
-- importacao_carga aceita os dois modulos novos (CAIXA, MINIMOS).
-- =====================================================================

ALTER TABLE importacao_carga DROP CONSTRAINT ck_carga_modulo;
ALTER TABLE importacao_carga ADD CONSTRAINT ck_carga_modulo
    CHECK (modulo IN ('FOLHA', 'EXECUCAO', 'ARRECADACAO', 'CAIXA', 'MINIMOS'));

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app') THEN
        GRANT INSERT, UPDATE ON fiscal_caixa_saldo, fiscal_caixa_obrigacao, fiscal_minimo_constitucional TO sig_app;
    END IF;
END
$do$;
