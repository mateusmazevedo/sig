# Privilégios do banco: `sig_owner` (migração) × `sig_app` (aplicação)

Documento de referência para o isolamento por município (`tenant_id` + Row-Level Security).
Os fatos foram conferidos no código (migrations V1 a V14, `application.yml`, `docker/postgres/init`,
`IntegrationTestBase`) e na suíte de integração (`mvn verify`, testes passando na última execução do `mvn verify`).

## 1. Os dois papéis

| Papel | Usado por | Atributos | Como é criado |
|---|---|---|---|
| `sig_owner` | Flyway (migrações), limpeza dos testes, carga de dados | Dono do esquema. No contêiner de desenvolvimento é **superusuário** | `POSTGRES_USER` do `docker-compose.yml` |
| `sig_app` | Aplicação (`SIG_DB_USER`, padrão do `application.yml`) | `LOGIN NOSUPERUSER NOBYPASSRLS` | `docker/postgres/init/01-roles.sql` (desenvolvimento). Em ambiente real, o DBA cria o papel |

**Regra que sustenta o isolamento:** `sig_app` nunca pode ser superusuário nem ter `BYPASSRLS`.
Superusuário ignora RLS, mesmo com `FORCE ROW LEVEL SECURITY`.

## 2. Como o `sig_app` recebe privilégios

Desde a **V12** os privilégios são **explícitos**, na própria migração, e não dependem de default
privileges herdados. A V12 faz duas coisas:

1. `REVOKE ALL` do `sig_app` em todas as tabelas e sequências do esquema público;
2. `GRANT` apenas da matriz da seção 3.

A V12 fica guardada por `IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sig_app')`. Sem o
papel, ela só registra um aviso. Isso segue o padrão das V6, V9 e V10.

**Default privileges removidos:** o `ALTER DEFAULT PRIVILEGES` (que dava SELECT, INSERT, UPDATE e
DELETE em toda tabela nova) saiu do script de init do Docker e da `IntegrationTestBase`. Assim:

- uma tabela nova criada numa migração **sem** grant explícito não fica acessível ao `sig_app`.
  Os testes quebram com `permission denied`, o mesmo que aconteceria em produção;
- os testes validam a V12 de verdade, porque nada mais concede acesso ao `sig_app`.

**Atenção para bancos que já existem** (ex.: o volume de desenvolvimento criado antes da V12):
o default privilege antigo continua lá, mas a V12 faz `REVOKE ALL` e reaplica a matriz. Para
tabelas criadas **depois** da V12, cada migração nova precisa conceder ao `sig_app` o que a
aplicação usa.

### Flyway não deve rodar como `sig_app`

O `application.yml` não define `spring.flyway.user`. Sem `SPRING_FLYWAY_USER`, o Flyway usa o
usuário da aplicação. O README já define `SPRING_FLYWAY_USER=sig_owner`. Em ambiente real, isso
precisa ser obrigatório na configuração de deploy (ainda pendente, seção 5).

## 3. Privilégios de `sig_app`, por tabela (estado após a V18)

RLS = policy `tenant_isolation` (`USING` e `WITH CHECK` por `app.tenant_id`), com `FORCE`.

| Tabela | RLS | Privilégios de `sig_app` |
|---|---|---|
| `tenant` | **não** (sem `tenant_id`; catálogo global para resolver o subdomínio) | **SELECT só em colunas** (`id`, `nome`, `subdominio`, `ativo`, `config` e os parâmetros LRF/aditivo/bloqueio). **Sem INSERT, UPDATE ou DELETE** (V13) |
| `contrato`, `aditivo_contrato`, `comprovante_terceirizada`, `folha_mensal_resumo`, `lrf_apuracao_mensal` | sim | SELECT, INSERT, UPDATE. **Sem DELETE** |
| `perfil`, `usuario` | sim | SELECT, INSERT, UPDATE. **Sem DELETE** |
| `usuario_perfil` | sim | SELECT, INSERT, UPDATE, DELETE (**DELETE mantido**: `orphanRemoval` do `Usuario`) |
| `processo` | sim | SELECT, INSERT, UPDATE. **Sem DELETE** |
| `processo_movimentacao` | sim | **SELECT apenas**. Histórico imutável: privilégio + trigger `trg_mov_imutavel` + `@Immutable` |
| `fluxo_transicao` | sim; `tenant_id IS NULL` = fluxo padrão, lido por todos | SELECT, INSERT, UPDATE. **Sem DELETE** |
| `assinatura_lote`, `assinatura` | sim | SELECT, INSERT, UPDATE. **Sem DELETE** |
| `escalonamento_politica` | sim | SELECT, INSERT, UPDATE. **Sem DELETE** |
| `escalonamento_disparo` | sim | SELECT, INSERT |
| `evento_outbox` | sim | SELECT, INSERT, e UPDATE **só** em `proxima_tentativa_em`, `tentativas`, `ultimo_erro`, `publicado_em` (o relay do n8n grava só esses campos) |
| `fiscal_folha_vinculo` | sim (`FORCE`) | **SELECT apenas** (V14). Sem ingestão por planilha; só `sig_owner` grava |
| `fiscal_receita_fonte`, `fiscal_execucao_secretaria`, `fiscal_folha_secretaria`, `fiscal_caixa_saldo`, `fiscal_caixa_obrigacao`, `fiscal_minimo_constitucional` | sim (`FORCE`) | **SELECT, INSERT, UPDATE** (V15/V16): a carga por planilha faz upsert. Sem DELETE nem TRUNCATE |
| `divida_ativa` | sim (`FORCE`) | **SELECT, INSERT, UPDATE** (V17): carga por planilha (módulo `DIVIDA_ATIVA`), upsert. Agregado por tributo × faixa × bairro, nada nominal. Sem DELETE nem TRUNCATE |
| `auditoria_log` | sim (`FORCE`) | **SELECT, INSERT** (V17): trilha append-only. Trigger `fn_auditoria_imutavel` recusa UPDATE/DELETE até para o dono; sem TRUNCATE para `sig_app`. Gravada em despacho, assinatura em lote, carga de arquivo e emissão do Dossiê TCE |
| `licitacao` | sim (`FORCE`) | **SELECT, INSERT, UPDATE** (V18): ciclo de compras (Lei 14.133). Etapa e situação mudam por UPDATE; compra nunca é apagada. Sem DELETE nem TRUNCATE |
| `licitacao_etapa` | sim (`FORCE`) | **SELECT, INSERT, UPDATE** (V18): histórico de passagens por etapa (UPDATE só para fechar `saiu_em`). Base do tempo médio e dos gargalos. Sem DELETE nem TRUNCATE |
| `processo_anexo` | sim (`FORCE`) | **SELECT, INSERT** (V19): arquivos anexados ao processo (`bytea` + SHA-256 calculado no servidor). Imutável: sem UPDATE, DELETE nem TRUNCATE; correção é um novo anexo. O envio entra na `auditoria_log` (`ANEXO_ENVIADO`) |
| `simulacao_cenario` | sim (`FORCE`) | **SELECT, INSERT** (V18): cenários guardados do Simulador (premissas + resumo). O cálculo do simulador roda em transação somente-leitura e não grava nada; só “guardar” insere aqui. Sem UPDATE, DELETE nem TRUNCATE |
| `secretaria` | sim (`FORCE`) | **SELECT, INSERT, UPDATE** (V15). Sem DELETE: secretaria desativa (`ativo`), não some |
| `importacao_carga` | sim (`FORCE`) | **SELECT, INSERT** (V15). Trilha imutável de cada planilha (quem, quando, hash SHA-256, linhas) |
| `vw_competencia_pagamento`, `vw_folha_vigente` (views `security_invoker`) | herdam o RLS das tabelas | SELECT |
| Sequências do esquema | — | USAGE, SELECT (hoje não há nenhuma) |

Nenhum papel recebe TRUNCATE, nenhum é dono de tabela e nenhum tem superusuário ou `BYPASSRLS`.

## 4. Isolamento: o que foi verificado

- Toda tabela de negócio com `tenant_id` tem RLS com `FORCE`. A lista confere com as migrações
  V1, V2, V6, V9 e V10.
- Sem `app.tenant_id` na transação, `NULLIF(...)` resolve para `NULL` e nenhuma linha aparece
  (falha fechada). Teste: `ContratoIntegrationTest.semTenantNaoEnxergaNada`.
- Gravação em nome de outro município é barrada pelo `WITH CHECK`. Teste:
  `ContratoIntegrationTest.tenantANaoInsereEmNomeDoTenantB`.
- Aditivo apontando para contrato de outro município é barrado pelo trigger
  `fn_aditivo_aplicar`. Teste: `ContratoIntegrationTest.tenantANaoCriaAditivoEmContratoDoTenantB`.
- SQL nativo continua contido pelo RLS, e agora o `DELETE` é negado pelo privilégio. Teste:
  `ContratoIntegrationTest.sqlNativoEContidoPeloRls`.
- Negações e permissões de privilégio, como contrato de teste: `PrivilegiosBancoIntegrationTest`
  (DELETE negado nas 16 tabelas do núcleo que não têm exclusão física; `usuario_perfil` permitido;
  histórico só leitura; `evento_outbox` atualiza o estado de entrega).
- Esses testes rodam como `sig_app`, então o RLS e os privilégios se aplicam de verdade.

**Limitação:** o `sig_owner` é superusuário no contêiner de teste. Consultas feitas por ele
(`criarUsuario`, `adminJdbc`, `BootstrapAdminMigrationTest`) **não** provam RLS. Nelas o filtro
de tenant e de e-mail precisa estar explícito no SQL.

## 5. Migração V13: restrição da tabela `tenant`

A V12 ainda dava a `sig_app` SELECT, INSERT e UPDATE na tabela inteira. A V13 fecha isso:

- **INSERT e UPDATE saem.** Município não é criado nem alterado pela API. Quem cadastra é o dono do esquema.
- **SELECT volta só nas colunas usadas**: `id`, `nome`, `subdominio`, `ativo`, `config` e os parâmetros LRF,
  aditivo e modo de bloqueio. `cnpj`, `codigo_ibge`, `uf` e a auditoria (`created_at`, `updated_by`,
  `version` etc.) ficam fora do alcance da aplicação.
- Verificado no código: nenhuma entidade JPA mapeia `tenant`. Os repositórios que leem a tabela
  (`TenantCatalogoRepository`, `TenantParametrosRepository`) citam só essas colunas.
- Testes: `PrivilegiosBancoIntegrationTest` (`tenantNaoECriadoNemAlteradoPelaApp`,
  `tenantLeOsCamposQueAAplicacaoUsa`, `tenantNaoExpoeCamposAlemDoNecessario`).

A resolução por subdomínio e o tema do login continuam funcionando: dependem só de `subdominio`, `ativo` e `config`.

## 6. Integrações externas e privilégios

- **n8n (`AntiGavetaRelay`)**: o relay grava em `evento_outbox` só o estado de entrega. A
  `Idempotency-Key` é a `chave_idempotencia` do evento, então um reenvio depois de falha de commit não
  duplica a cobrança no n8n. Sem `SIG_N8N_WEBHOOK_URL`, o relay fica em espera e não consome tentativas.
- **Gov.br**: nenhuma tabela nova nesta fase. O `state` do OAuth é assinado (HMAC), sem estado no banco.
  O callback é público (`permitAll`), e a proteção é o `state`. Ele só vale com o subdomínio do próprio município.
  A assinatura PKCS#7 é verificada com BouncyCastle (`bcpkix-jdk18on`): a assinatura confere com o documento,
  e a cadeia chega a uma âncora ICP-Brasil dentro da validade.
- **Anti-Gaveta, resumo agregado**: `GET /api/v1/escalonamento/resumo` devolve só as três contagens, filtradas
  por `tenant_id` (RLS). É o único trecho do painel de cobranças que o service worker guarda (`ROTAS_PAINEL`).
  A lista nominal (`/api/v1/escalonamento/alertas`) continua fora do cache, por LGPD.

### Módulos fiscais (V14)

`GET /api/v1/fiscal/arrecadacao`, `/execucao-orcamentaria` e `/folha-de-pagamento` (papéis `PREFEITO`, `SECRETARIO`,
`FINANCEIRO`, `CONTROLE_INTERNO`; `Cache-Control: no-store`; fora do `ROTAS_PAINEL`, então nunca vão ao cache do
service worker). Dados agregados por competência, sem nada nominal. O percentual de pessoal sobre a RCL vem da
apuração da LRF (`lrf_apuracao_mensal`), sem duplicar a conta. Cobertura: `FiscalRlsIntegrationTest` (RLS ligado e
forçado, isolamento por município em cada tabela, falha fechada sem tenant, privilégios só de leitura, restrições) e
`FiscalApiIntegrationTest` (papéis, isolamento pela API, competência, 404 sem dados).

### Exportação em PDF

`GET /api/v1/fiscal/folha-de-pagamento/exportar`, `/api/v1/contratos/exportar`, `/api/v1/comprovantes/{id}/exportar` e
`/api/v1/processos/{id}/exportar` usam os mesmos papéis das rotas JSON equivalentes. O `RelatorioPdfService` (OpenPDF) não
consulta dados: o conteúdo vem dos services dos módulos, já sob o tenant da requisição (filtro do Hibernate + RLS), e a
única leitura própria é o nome do município no cabeçalho. Empresa terceirizada só baixa comprovante do próprio CNPJ.
Respostas com `Cache-Control: no-store`, fora do cache do service worker. Cobertura: `RelatorioPdfApiIntegrationTest`
(extrai o texto do PDF e confere que o município A nunca recebe dado do B).

### Secretarias e carga de dados (V15)

- `secretaria` (id, tenant_id, codigo, nome, ativo) é única por município (código e nome). `usuario`, `contrato`,
  `fiscal_execucao_secretaria` e `fiscal_folha_secretaria` ganham `secretaria_id` com **FK composta
  `(tenant_id, secretaria_id)`**: uma secretaria de outro município não pode ser referenciada nem por engano.
  As duas tabelas fiscais passam a ter uma linha por `(competencia, secretaria_id)` e perdem a coluna de nome.
- **Escopo (aplicação, não RLS):** PREFEITO, MASTER, ADMIN_LOCAL e os demais papéis do município veem todas as
  secretarias; SECRETARIO e GESTOR_CONTRATO só a própria (claim `secretaria_id` do JWT). Sem secretaria vinculada,
  o acesso falha fechado (não vê nada). Arrecadação, vínculos e pessoal/mínimos são do município inteiro e ficam
  fora do alcance de quem é restrito. O RLS por `tenant_id` continua sendo a barreira entre municípios.
- **Carga (`POST /api/v1/importacao/carga`):** `tenant_id` e secretaria vêm do token, nunca da planilha. Linha de
  outra secretaria cancela a carga inteira (403, nada é gravado); erro de dado em uma linha não impede as demais.
  Reenviar a competência substitui os valores (upsert), sem duplicar. Processos ainda não têm vínculo com
  secretaria e, por isso, não são filtrados por ela.

- **Gestão de acessos:** `/api/v1/usuarios` é de ADMIN_LOCAL, PREFEITO e MASTER (operação da plataforma). SECRETARIO e
  GESTOR_CONTRATO só são criados (ou promovidos) com secretaria (422 `SECRETARIA_OBRIGATORIA`); secretaria de outro
  município é 404. Mudança de perfil ou secretaria vale a partir do próximo login (claims do JWT).

## 7. Pendências

1. **`spring.flyway.user` obrigatório** em ambiente real, com `sig_owner` como dono e **sem**
   superusuário. Com `FORCE` ativo, o dono também fica sujeito ao RLS, então as migrações que
   gravam dados precisam definir `app.tenant_id` (a V3 já faz isso).
2. **Verificar a V13 no banco de desenvolvimento** (volume já existente): a migração roda na próxima subida
   com `sig_owner`.
3. **Manter a matriz em dia:** cada tabela nova precisa de grant na migração que a cria.
   **Carga dos dados fiscais:** a planilha (V15/V16) cobre folha, execução, arrecadação, caixa e mínimos
   constitucionais. Só os vínculos de pessoal seguem sem ingestão (só `sig_owner` grava).
4. **Gov.br, ainda em aberto:** ligar o `ValidadorCadeiaIcpBrasil` ao recebimento dos pacotes de assinatura
   (hoje ele existe e é testado, mas nenhum fluxo o chama), início do fluxo de autorização por município, e
   persistência do vínculo e do token. Ver o `GovBrCallbackController` e o `ValidadorCadeiaIcpBrasil`.
   A revogação (CRL) fica ligada em produção e desligada nos testes, porque os certificados de teste não têm CRL.

## 8. Como reproduzir a verificação

```bash
cd sig-mvp
DOCKER_API_VERSION=1.44 mvn -B verify -DargLine="-Dapi.version=1.44 -DDOCKER_API_VERSION=1.44"
```

O `-Dapi.version=1.44` é necessário com o Docker Desktop atual (API 1.54), porque o docker-java
do Testcontainers envia uma versão de API antiga que o daemon recusa com `400` no `/info`.
