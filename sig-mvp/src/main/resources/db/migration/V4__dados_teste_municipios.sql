-- =====================================================================
-- SIG | V4: dados de teste para o white-label (DESENVOLVIMENTO)
--
-- Dois municipios com identidade visual propria e um prefeito em cada um:
--   Prefeitura de Rosario   (rosario)  azul escuro premium  #0f172a   prefeito@rosario.ma.gov.br
--   Prefeitura de Sao Luis  (saoluis)  vermelho escuro      #7f1d1d   prefeito@saoluis.ma.gov.br
-- Senha dos dois usuarios: 123456 (conhecida de proposito; NAO e para producao).
--
-- TRAVA DE SEGURANCA: o script so insere algo quando o placeholder Flyway ${dados_teste} vale 'true'
-- (application.yml: padrao true em desenvolvimento, variavel SIG_DADOS_TESTE). Em qualquer ambiente real
-- defina SIG_DADOS_TESTE=false ANTES da primeira subida: a migracao roda mesmo assim (o historico do Flyway
-- fica igual em todos os ambientes), mas nao cria municipio nem usuario nenhum. Os testes de integracao
-- tambem rodam com false para nao colidir com os municipios que eles mesmos criam.
--
-- cnpj e uma COLUNA OBRIGATORIA e unica: os valores abaixo sao PLACEHOLDERS (nao sao os CNPJs reais das
-- prefeituras). codigo_ibge fica nulo. Ajuste com os dados reais antes de qualquer uso fora de teste.
-- O hash e o BCrypt (custo 12) de "123456", o mesmo padrao do bootstrap do master na V3.
-- O trigger trg_tenant_perfis (V2) cria os perfis do municipio ao inserir o tenant.
-- O RLS (FORCE) vale ate para o dono das tabelas: app.tenant_id e definido por municipio na transacao.
-- =====================================================================
DO $do$
DECLARE
    v_hash  constant text := '$2a$12$hDs2ylCREffxnbmRlRKYeeRjwYjcJXc.GPFeATMCnt.LI8yC7z0IG';
    v_ros   constant uuid := '00000000-0000-4000-8000-000000a370b1';
    v_ros_u constant uuid := '00000000-0000-4000-8000-000000a370b2';
    v_sl    constant uuid := '00000000-0000-4000-8000-000000a370c1';
    v_sl_u  constant uuid := '00000000-0000-4000-8000-000000a370c2';
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V4: dados de teste desligados (dados_teste=${dados_teste}); nada foi inserido.';
        RETURN;
    END IF;

    INSERT INTO tenant (id, nome, cnpj, uf, subdominio, config) VALUES
        (v_ros, 'Prefeitura de Rosário',  '00000000000101', 'MA', 'rosario',
         '{"tema": {"corPrimaria": "#0f172a", "corSecundaria": "#0ea5e9"}}'::jsonb),
        (v_sl,  'Prefeitura de São Luís', '00000000000102', 'MA', 'saoluis',
         '{"tema": {"corPrimaria": "#7f1d1d", "corSecundaria": "#f59e0b"}}'::jsonb);

    -- Rosario
    PERFORM set_config('app.tenant_id', v_ros::text, true);
    INSERT INTO usuario (id, tenant_id, email, nome, senha_hash, deve_trocar_senha)
    VALUES (v_ros_u, v_ros, 'prefeito@rosario.ma.gov.br', 'Prefeito de Rosário', v_hash, false);
    INSERT INTO usuario_perfil (tenant_id, usuario_id, perfil_id)
    SELECT v_ros, v_ros_u, id FROM perfil WHERE tenant_id = v_ros AND codigo = 'PREFEITO';

    -- Sao Luis
    PERFORM set_config('app.tenant_id', v_sl::text, true);
    INSERT INTO usuario (id, tenant_id, email, nome, senha_hash, deve_trocar_senha)
    VALUES (v_sl_u, v_sl, 'prefeito@saoluis.ma.gov.br', 'Prefeito de São Luís', v_hash, false);
    INSERT INTO usuario_perfil (tenant_id, usuario_id, perfil_id)
    SELECT v_sl, v_sl_u, id FROM perfil WHERE tenant_id = v_sl AND codigo = 'PREFEITO';

    PERFORM set_config('app.tenant_id', '', true);
END
$do$;
