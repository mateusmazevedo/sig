# SIG — Sistema Integrado de Gestão Municipal

Plataforma multi-município (multi-tenant) para a gestão de uma prefeitura: processos e despachos, assinatura em lote, contratos e aditivos, painéis fiscais da LRF, dívida ativa, ciclo de compras (Lei 14.133) e um simulador de cenários orçamentários.

> Projeto de portfólio. Todos os dados de demonstração são fictícios.

## Destaques técnicos

- **Isolamento por município em duas camadas:** `tenant_id` em toda tabela com PostgreSQL **Row Level Security** (`ENABLE` + `FORCE`) e usuário de aplicação sem `BYPASSRLS`. Os privilégios estão documentados em [`docs/privilegios-banco.md`](docs/privilegios-banco.md).
- **Trilha de auditoria append-only:** trigger no banco recusa `UPDATE`/`DELETE`, até para o dono do esquema.
- **Simulador de cenários:** recalcula LRF, mínimos constitucionais e caixa em memória, em transação somente-leitura; há teste de integração que prova que o banco principal não muda.
- **Ciclo de compras:** tempo médio por etapa e detecção de gargalos ("Travado no Parecer Jurídico há 21 dias").
- **Dossiê TCE e relatórios em PDF**, assinatura digital em lote e fila anti-gaveta.
- **Migrações Flyway** (V1–V18) e **342 testes** de backend com Testcontainers, mais testes de frontend com Vitest.

## Stack

| Camada | Tecnologias |
| --- | --- |
| Backend (`sig-mvp`) | Java 21, Spring Boot 3.3, Spring Security (JWT), JPA/JDBC, Flyway, OpenPDF |
| Banco | PostgreSQL 16 com RLS |
| Frontend (`sig-web`) | Vue 3, TypeScript, Vite, Pinia, Tailwind CSS, ECharts, PWA |
| Testes | JUnit 5, Testcontainers, MockMvc, Vitest, vue-tsc |

## Rodando

Veja [`docs/DESENVOLVIMENTO.md`](docs/DESENVOLVIMENTO.md) para o passo a passo completo. O caminho mais rápido, sem backend e com dados de demonstração:

```bash
cd sig-web && npm install && npm run dev:mock
```

Senha do login de demonstração: `demo1234`.
