-- =====================================================================
-- SIG | V11 (Pilar 3, Etapa 2): celular do usuario para o gatilho de WhatsApp
--
-- telefone_whatsapp guarda so os digitos: DDD + numero (10 ou 11 digitos, ex.: 98988887777).
-- O codigo do pais (55) e acrescentado pelo relay na hora do envio, nao fica gravado.
-- A coluna e opcional: usuario sem celular continua valido, mas o relay so entrega a quem tem numero.
-- O RLS da tabela usuario nao muda; a coluna herda a policy tenant_isolation existente.
--
-- Dado de demonstracao (secretario de Sao Luis com celular), so quando ${dados_teste} = 'true'.
-- O numero e ficticio. Senha: 123456 (mesmo hash do prefeito da V4; NAO e para producao).
-- =====================================================================

ALTER TABLE usuario
    ADD COLUMN telefone_whatsapp varchar(11);

ALTER TABLE usuario
    ADD CONSTRAINT ck_usuario_telefone_whatsapp
        CHECK (telefone_whatsapp IS NULL OR telefone_whatsapp ~ '^[1-9][0-9]{9,10}$');

DO $do$
DECLARE
    v_hash  constant text := '$2a$12$hDs2ylCREffxnbmRlRKYeeRjwYjcJXc.GPFeATMCnt.LI8yC7z0IG';
    v_sl    constant uuid := '00000000-0000-4000-8000-000000a370c1';
    v_sec   constant uuid := '00000000-0000-4000-8000-000000a370c3';
BEGIN
    IF '${dados_teste}' <> 'true' THEN
        RAISE NOTICE 'V11: dados de teste desligados (dados_teste=${dados_teste}); nenhum secretario de demonstracao criado.';
        RETURN;
    END IF;

    PERFORM set_config('app.tenant_id', v_sl::text, true);
    INSERT INTO usuario (id, tenant_id, email, nome, senha_hash, deve_trocar_senha, telefone_whatsapp)
    VALUES (v_sec, v_sl, 'secretario@saoluis.ma.gov.br', 'Secretário de Gestão (demonstração)', v_hash, false, '98988887777');
    INSERT INTO usuario_perfil (tenant_id, usuario_id, perfil_id)
    SELECT v_sl, v_sec, id FROM perfil WHERE tenant_id = v_sl AND codigo = 'SECRETARIO';

    PERFORM set_config('app.tenant_id', '', true);
END
$do$;
