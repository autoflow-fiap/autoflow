# AutoFlow

Sistema de gerenciamento de ordens de serviço para oficinas. A aplicação reúne uma SPA Angular e um backend Spring Boot
organizado em Clean Architecture. Implementa cadastro e consulta operacional de clientes, veículos, usuários, serviços e
ordens de serviço, além de orçamento público e acompanhamento de status. O schema PostgreSQL é mantido por migrations
Flyway neste repositório.

Visão geral da [arquitetura-alvo aprovada da Fase 4 e seus diagramas oficiais](docs/diagramas/fase-4/README.md).

## Tecnologias e papel na arquitetura

### Fase 3 — baseline implementada

Esta seção descreve a aplicação existente da Fase 3. O diagrama abaixo permanece como registro do baseline e não representa a arquitetura-alvo da Fase 4.
O login serverless consulta credenciais no DynamoDB por uma chave derivada com HMAC; o backend usa RDS PostgreSQL para os dados de negócio. A configuração versionada está representada abaixo; recursos ativos na AWS não foram verificados.

- Backend: Java 21, Spring Boot 3.5, Spring Security, JPA e Flyway.
- Frontend: Angular 17, TypeScript e Angular Material.
- Execução: Docker, Kubernetes e Terraform; CI/CD por GitHub Actions.
- Observabilidade: agente New Relic, logs JSON correlacionados e eventos de negócio.

O Terraform deste repositório gerencia workloads e serviços Kubernetes, ConfigMaps, HPA e configuração Nginx. O
`autoflow-infra` declara VPC/EKS, API Gateway HTTP API v2, VPC Link, ALB interno e integração New Relic;
`autoflow-db` provisiona o RDS; `autoflow-lambda` mantém a autenticação serverless.

```mermaid
flowchart LR
  Browser[Navegador / Angular] -->|HTTPS e rotas de negócio| API[API Gateway HTTP API v2]
  API -->|POST /auth/login| Lambda[Lambda CPF/CNPJ e JWT]
  API -->|VPC Link| ALB[ALB interno]
  ALB --> FE[Nginx / frontend no EKS]
  ALB --> BE[Spring Boot no EKS]
  Lambda -->|consulta por HMAC| Credenciais[(DynamoDB de credenciais)]
  BE --> DB
  BE -.->|APM, logs e métricas — se habilitados| NR[New Relic]
```

Para a arquitetura C4, rede, autenticação e integração entre os serviços, consulte
[arquitetura do API Gateway](https://github.com/autoflow-fiap/autoflow-infra/blob/develop/docs/api-gateway/arquitetura.md).
O fluxo de abertura da OS está em [fluxo_principal.md](docs/diagramas-sequencia/fluxo_principal.md).

## Arquitetura-alvo aprovada da Fase 4

A arquitetura aprovada separa o negócio em três serviços independentes: este repositório `autoflow` mantém Atendimento/OS, a coordenação interna da Saga e a SPA Angular; [`autoflow-billing`](https://github.com/autoflow-fiap/autoflow-billing) mantém Orçamento e Cobrança; [`autoflow-execucao`](https://github.com/autoflow-fiap/autoflow-execucao) mantém Diagnóstico, Estoque e Execução. `autoflow-ordemservico` fica fora da arquitetura ativa, com histórico preservado. O PR #130 foi integrado a `develop` e seus checks passaram; isso não comprova compatibilidade contratual ponta a ponta nem implantação. O mapa completo está em [01 — Arquitetura](docs/diagramas/fase-4/01-arquitetura.md) e na [ADR-011](docs/adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md). A arquitetura *as built* e os contratos implementados continuam pendentes de validação F4-12/F4-02. Para pagamentos nesta entrega, Billing mantém somente o simulador Mercado Pago, conforme [RFC-004](docs/rfc/RFC-004-pagamentos-simulados-fase-4.md) e [ADR-012](docs/adr/ADR-012-pagamentos-simulados-fase-4.md); a integração real continua no enunciado oficial e não é declarada dispensada.

### Fundação local preparada

A stack local integrada usa Java 21, Spring Boot 3.5.14, Maven Wrapper 3.9.15, instâncias PostgreSQL 16 independentes para Atendimento e Billing, ExtendDB 1.0.0 como emulador compatível com DynamoDB e ElasticMQ 1.7.1 como emulador SQS, com quatro destinos lógicos e DLQs. Os perfis preparados são `local`, `test`, `homolog` e `production`.

| Serviço ou dependência | Porta local |
|---|---:|
| Atendimento/OS | 8083 |
| Billing | 8082 |
| Execution | 8084 |
| PostgreSQL de Atendimento | 5433 |
| PostgreSQL de Billing | 5434 |
| ExtendDB | 8000 |
| ElasticMQ | 9324 |

Os testes iniciais de conectividade, inicialização, mensageria e persistência passaram; builds Docker e a verificação Maven ainda estão em validação. ExtendDB e ElasticMQ são ferramentas de desenvolvimento local e não equivalem integralmente a DynamoDB e SQS gerenciados. DynamoDB e SQS permanecem preferências de implantação condicionadas à validação operacional; MongoDB e RabbitMQ continuam alternativas de contingência. Nada nesta fundação comprova completude funcional ou infraestrutura AWS implantada.

A seção [Executar e validar localmente](#executar-e-validar-localmente) abaixo descreve a baseline da Fase 3. A fundação integrada da Fase 4 permanece preparada em trabalho técnico não publicado e em validação complementar.

A Saga orquestrada foi escolhida para tornar checkpoints, esperas por decisão humana, execução por orçamento aprovado e fechamento por OS explícitos e recuperáveis. O módulo coordenador fica dentro de Atendimento/OS porque esse serviço é autoridade do ciclo global; os demais serviços continuam donos de seus dados e efeitos.

## Executar e validar localmente

Requisitos: Java 21, Maven, Node.js 20+, npm 10+ e PostgreSQL. Para subir a stack Compose, configure um `.env` local
com os valores necessários à [aplicação e ao banco local](docs/variables-and-secrets.md) e execute:

```bash
docker compose up -d --build
```

Sem Compose, inicie o backend com PostgreSQL configurado e, em outro terminal, o frontend:

```bash
cd backend
mvn spring-boot:run

# Em outro terminal
cd frontend
npm ci
npm start
```

O backend local usa `http://localhost:8081`; o frontend usa `http://localhost:4200`. Testes e comandos adicionais estão
nos READMEs de [backend](backend/README.md), [frontend](frontend/README.md) e no [guia de qualidade](docs/testing-and-quality.md).

Os [Dockerfiles do backend](backend/Dockerfile) e [frontend](frontend/Dockerfile) são usados para build das imagens.
O CI constrói as imagens sem publicá-las.

Para Kubernetes local, use Minikube, Kind ou Kubernetes do Docker Desktop. O perfil e o exemplo de Secret sem credenciais
estão em [`k8s-local/`](k8s-local/); não reutilize valores locais em AWS.

## API, autenticação e banco

- [OpenAPI versionado e guia da API](docs/openapi/README.md)
- [Especificação OpenAPI JSON](docs/openapi/autoflow-api.json)
- [Coleção Postman de autenticação CPF/JWT](backend/postman/autoflow-serverless-auth.postman_collection.json)
- Swagger local: <http://localhost:8081/swagger-ui.html>; OpenAPI em <http://localhost:8081/v3/api-docs>.
- Diagrama ER e justificativa PostgreSQL: [autoflow-db](https://github.com/autoflow-fiap/autoflow-db/blob/develop/docs/diagrama-er.md)
  e [RFC-001](https://github.com/autoflow-fiap/autoflow-db/blob/develop/docs/RFC-001.md).

O login serverless recebe CPF/CNPJ e senha no API Gateway, que invoca a Lambda. Rotas de negócio usam Bearer JWT; o
backend valida assinatura, claims, estado e perfil atual do usuário. O contrato e os cenários de teste estão no guia
OpenAPI e na [sequência de autenticação](https://github.com/autoflow-fiap/autoflow-infra/blob/develop/docs/api-gateway/arquitetura.md).

O backend envia notificações de ordens de serviço por SMTP.

## Implantação e CI/CD

`develop` corresponde a `homolog`; `main`, a `production`. A ordem de dependências é VPC/EKS, RDS, Lambda, API Gateway,
aplicação e New Relic. Os workflows são independentes; consulte [operação de CI/CD](.github/CI-CD-AWS.md) e
[Variables e Secrets](docs/variables-and-secrets.md).

- `ci.yml` valida Pull Requests para `develop`/`main` e pushes para `develop`, `main` e `feature/**`: testes, builds,
  análise estática/segurança e Terraform sem Apply AWS.
- `pipeline.yml` recebe `push` em `develop`/`main`. O caminho automático exige a Repository Variable correspondente
  (`AUTO_CD_ENABLED_HOMOLOG` ou `AUTO_CD_ENABLED_PRODUCTION`) igual a `true` e sucesso da CI para o mesmo SHA; executa
  Plan, não publica imagens nem aplica recursos.
- No `workflow_dispatch`, `apply=false` executa Plan. `apply=true` publica imagens com tag SHA, gera Plan e solicita
  aprovação separada para Apply e rollout. Smoke tests são executados após o Apply ou por dispatch com
  `smoke_tests_only=true`.
- Os smoke tests usam o Environment validado pelo gate (`homolog` para `develop`, `production` para `main`), inclusive
  na execução isolada. A proteção configurada para esse Environment também se aplica ao job.
- Apply exige `TERRAFORM_APPLY_APPROVAL_CONFIGURED=true` e usa o GitHub Environment selecionado (`homolog` ou
  `production`); configure Required reviewers e restrições de branch nesses Environments. `main` exige proteção de branch.
- `pr-automatico.yaml` cria Pull Request para `develop` conforme seus filtros.

Configure proteção de branch em `develop` e `main` para exigir Pull Request e checks da CI.

O Terraform declara o HPA do backend entre 1 e 3 réplicas, com alvo médio de CPU de 50%; o cluster deve expor
`metrics.k8s.io` para o autoscaling funcionar. O agente APM Java usa `ENABLE_NEWRELIC_APM`; monitoramento Kubernetes,
dashboards, alertas e Synthetic são gerenciados pelo root `autoflow-infra` conforme suas Variables.

## Documentação relacionada

- [Contratos técnicos de integração da Fase 4](docs/contracts/fase-4/README.md)
- [Regras funcionais oficiais da Fase 4](docs/requisitos-funcionais-fase-4.md)
- [RFC-003 — análise arquitetural consolidada da Fase 4](docs/rfc/RFC-003-microsservicos-fase-4.md)
- [RFC-004 — escopo de pagamentos simulados](docs/rfc/RFC-004-pagamentos-simulados-fase-4.md)
- [ADR-003 — fronteiras dos microsserviços da Fase 4 (aceita pelo time)](docs/adr/ADR-003-fronteiras-microsservicos-fase-4.md)
- [ADR-004 — cobrança única por OS (aceita pelo time)](docs/adr/ADR-004-cobranca-unica-por-os.md)
- [ADR-005 — Saga orquestrada (aceita pelo time)](docs/adr/ADR-005-saga-orquestrada.md)
- [ADR-006 — coordenador hospedado em Atendimento/OS (aceita pelo time)](docs/adr/ADR-006-coordenador-no-atendimento-os.md)
- [ADR-007 — ciclo global e fechamento comercial](docs/adr/ADR-007-ciclo-global-e-fechamento-comercial.md)
- [ADR-008 — Sagas e recuperação](docs/adr/ADR-008-sagas-e-recuperacao.md)
- [ADR-009 — persistência, integração e pagamento (preferências condicionadas)](docs/adr/ADR-009-persistencia-integracao-pagamento.md)
- [ADR-010 — identidade e isolamento por filial](docs/adr/ADR-010-identidade-e-isolamento-filial.md)
- [ADR-011 — mapeamento dos repositórios ativos da Fase 4](docs/adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md)
- [ADR-012 — pagamentos simulados nesta entrega](docs/adr/ADR-012-pagamentos-simulados-fase-4.md)
- [Arquitetura e limites das camadas](docs/architecture.md)
- [Diagrama de sequência da abertura de OS](docs/diagramas-sequencia/fluxo_principal.md)
- [Fluxo de orçamento público](docs/fluxo-orcamento-publico.md)
- [ADR-001 — migração para Clean Architecture](docs/adr/ADR-001-sequencia-migracao-clean-architecture.md)
- [RFC-001 — migração para Clean Architecture](docs/rfc/RFC-001-migracao-clean-architecture.md)
- [ADR-002 — Kubernetes e Terraform](docs/adr/ADR-002-adocao-kubernetes-terraform.md)
- [RFC-002 — Kubernetes e Terraform](docs/rfc/RFC-002-kubernetes-terraform.md)
- [Recursos New Relic declarados pela infraestrutura](https://github.com/autoflow-fiap/autoflow-infra/blob/develop/infra/newrelic/README.md)
