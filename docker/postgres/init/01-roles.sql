-- Executado uma unica vez, na criacao do volume, como sig_owner (superusuario do contêiner).
-- Espelha o que IntegrationTestBase faz nos testes: o usuario da aplicacao NAO e superusuario nem
-- BYPASSRLS, entao o Row-Level Security realmente se aplica a ele.
CREATE ROLE sig_app LOGIN PASSWORD 'sig_app_pwd' NOSUPERUSER NOBYPASSRLS;
GRANT USAGE ON SCHEMA public TO sig_app;
-- Sem ALTER DEFAULT PRIVILEGES: os privilegios do sig_app nas tabelas sao concedidos pela migracao
-- V12 (explicita, sem DELETE onde nao ha exclusao fisica). Mesmo comportamento do banco de producao.
