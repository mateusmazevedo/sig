# SIG: ambiente de desenvolvimento

## Banco de dados

```bash
docker compose up -d        # PostgreSQL 16 em localhost:5432 (base sig)
docker compose ps           # aguarde "healthy"
docker compose down -v      # derruba e APAGA os dados
```

| Usuário | Senha | Uso |
| --- | --- | --- |
| `sig_owner` | `sig_owner_pwd` | dono do esquema (Flyway) |
| `sig_app` | `sig_app_pwd` | aplicação (sem `BYPASSRLS`) |

## Backend (`sig-mvp`)

```bash
cd sig-mvp

# Testes: o Testcontainers sobe o PRÓPRIO PostgreSQL (precisa de Docker ligado, não usa o do compose)
mvn -B verify

# Aplicação contra o banco do compose
SIG_DB_USER=sig_app SIG_DB_PASSWORD=sig_app_pwd \
SPRING_FLYWAY_USER=sig_owner SPRING_FLYWAY_PASSWORD=sig_owner_pwd \
SIG_JWT_SECRET="$(openssl rand -base64 48)" \
mvn spring-boot:run
```

## Frontend (`sig-web`)

```bash
cd sig-web && npm install
npm run dev:mock    # sem backend, dados de demonstração
npm run dev         # contra a API em localhost:8080
```

## Rodar tudo junto no macOS (sem dados de demonstração)

Pré-requisitos: Docker Desktop aberto, Java 21, Maven 3.9, Node 20+.

**Terminal 1** (banco + backend). A senha do master precisa ser definida **antes da primeira subida**:

```bash
read -s "SENHA?Senha do master: "; echo
export SIG_BOOTSTRAP_SENHA_HASH="$(htpasswd -bnBC 12 "" "$SENHA" | tr -d ':\n' | sed 's/$2y/$2a/')"
unset SENHA
docker compose up -d --wait
```

```bash
cd sig-mvp
SIG_DB_USER=sig_app SIG_DB_PASSWORD=sig_app_pwd \
SPRING_FLYWAY_USER=sig_owner SPRING_FLYWAY_PASSWORD=sig_owner_pwd \
SIG_JWT_SECRET="$(openssl rand -base64 48)" \
mvn spring-boot:run
```

**Terminal 2** (frontend):

```bash
cd sig-web
npm install
echo 'VITE_DEFAULT_TENANT=saoluis' > .env.local
npm run dev
```

Abra `http://localhost:5173` e entre com `prefeito@saoluis.ma.gov.br` e a senha `123456` (troca obrigatória no primeiro acesso).

Se o login aceitar `123456` em vez da sua senha, o banco foi criado antes de o hash ser exportado: `docker compose down -v` e refaça o Terminal 1.
Teste só do backend:

```bash
curl -s -X POST localhost:8080/api/v1/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"mateusmazevedoo@gmail.com","senha":"SUA_SENHA","dominio":"aetos"}'
```

## Municípios de teste (V4)

A migração `V4__dados_teste_municipios.sql` cria dois municípios para ver o white-label (senha `123456`, sem troca obrigatória):

| Município | Subdomínio | Cor primária | Prefeito |
| --- | --- | --- | --- |
| Prefeitura de Rosário | `rosario` | `#0f172a` | `prefeito@rosario.ma.gov.br` |
| Prefeitura de São Luís | `saoluis` | `#7f1d1d` | `prefeito@saoluis.ma.gov.br` |

No login do frontend, abra `http://localhost:5173/login?dominio=rosario` (ou `saoluis`) para escolher o município.
**Em qualquer ambiente real defina `SIG_DADOS_TESTE=false` antes da primeira subida**: a migração roda, mas não cria nada.
Os CNPJs dessas prefeituras são placeholders, não os reais.

A `V5__dados_demo_painel.sql` (mesma trava `SIG_DADOS_TESTE`) popula o painel com dados **fictícios**:

| Município | LRF | Contratos a vencer |
| --- | --- | --- |
| Rosário | 48,00% (verde, "Dentro do limite") | 2 de limpeza urbana, em 30 e 90 dias |
| São Luís | 53,20% (laranja, "Limite prudencial") | asfalto em 15, merenda em 45 e tecnologia em 60 dias |

Os vencimentos são contados a partir do dia em que a migração roda; com o passar dos dias eles "andam" para faixas mais próximas.
Para refazer o cenário: `docker compose down -v` e suba o backend de novo.

## Acesso master inicial (somente desenvolvimento)

A migração `V3__bootstrap_admin.sql` cria o município **Aetos Digital** (subdomínio `aetos`) e o usuário master.
O login é `mateusmazevedoo@gmail.com` com a senha **`123456`**, marcada para troca obrigatória
(`deve_trocar_senha`). **Em qualquer ambiente real, defina `SIG_BOOTSTRAP_SENHA_HASH` com um hash BCrypt
próprio ANTES da primeira subida** (`htpasswd -bnBC 12 "" 'SUA_SENHA' | tr -d ':\n' | sed 's/$2y/$2a/'`)
e troque a senha no primeiro acesso. Uma migração que já rodou não é refeita.
