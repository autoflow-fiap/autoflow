# Handoff da fundação local da Fase 4

Documento operacional inicial para a frente de infraestrutura. Descreve o que está preparado nesta branch, o que foi validado localmente e o que ainda depende de implementação/sincronização. Não substitui os contratos versionados nem configurações AWS implantadas.

## Repositórios e ownership

| Repositório | Responsabilidade do serviço ou plataforma | Aplicação / dados |
| --- | --- | --- |
| `autoflow-ordemservico` | Atendimento/OS, status oficial e coordenador interno da Saga | Atendimento é dono do seu banco PostgreSQL e das migrations em `backend/src/main/resources/db/migration/fase4/`. |
| `autoflow-billing` | Orçamento, decisões comerciais, cobrança e fatos financeiros | Billing é dono do seu banco PostgreSQL e das migrations em `backend/src/main/resources/db/migration/fase4/`. |
| `autoflow-execucao` | Diagnóstico, reparo, peças, insumos e execução operacional | Execution é dono dos modelos/tabelas DynamoDB e seus adaptadores; chaves e índices ainda não foram modelados. |
| `autoflow` | Baseline funcional Fase 3 preservada, frontend Angular e Compose legado; contém o Compose local de dependências da Fase 4 | O backend legado não foi removido nem declarado como extraído. |
| `autoflow-infra` | Plataforma AWS compartilhada: rede/EKS, API Gateway e configuração operacional New Relic | Ownership operacional do colega responsável por infraestrutura. |
| `autoflow-db` | Infraestrutura relacional existente, atualmente ligada ao RDS da baseline | Não define schema comum para todos os serviços; schema/migrations pertencem a cada serviço. |
| `autoflow-lambda` | Autenticação existente e emissão JWT | Integração final de autenticação entre APIs segue pendente. |
| `ai-assets` | Specs, contexto interno de IA e artefatos de investigação/handoff | Não é dependência de build nem fonte normativa de contratos. |

Ownership de aplicação (responsável por esta fundação): Atendimento/OS, Billing, Execution, coordenador Saga, Lambda/autenticação da aplicação, Angular, modelagem, migrations, adapters, Dockerfiles, Compose, configurações locais e testes. Ownership do colega: Terraform, AWS/RDS/DynamoDB/SQS, EKS/Kubernetes/manifests, API Gateway, IAM/secrets, CI/CD, quality gates, New Relic operacional, deploy e validação AWS. Instrumentação da aplicação e configuração operacional New Relic exigem sincronização. Nenhuma pessoa foi atribuída em card do Trello.

Cada serviço terá seu código, persistência, artefato, pipeline e infraestrutura sob ownership próprio. `autoflow-infra` compartilha a plataforma AWS; isso não torna compartilhados os dados ou pipelines dos serviços.

## Branches, bases e PRs

| Repositório / worktree | Branch desta fundação | SHA-base exato | Situação/dependência |
| --- | --- | --- | --- |
| `autoflow` — `F:\dev\FIAP-POS-ARCH\autoflow-f4-08-local-foundation` | `feature/f4-08-local-foundation` | `fcd82396bc765f1213e9dab88247221c227ae367` | Baseia-se no commit publicado dos contratos F4-02 enquanto PRs documentais seguem independentes. |
| `autoflow-ordemservico` — `F:\dev\FIAP-POS-ARCH\autoflow-ordemservico-f4-08-foundation` | `feature/f4-08-atendimento-foundation-setup-app` | `49fe3f16f7482abe72cedd03da19f23e2e7a5220` | Derivada da `feature/setup-app` de Bruno; PR #5 aberto para `develop`, base original `34ec7efd72516816529c56220738cf28b17c7464`. |
| `autoflow-billing` — `F:\dev\FIAP-POS-ARCH\autoflow-billing-f4-04-foundation` | `feature/f4-04-billing-foundation` | `35d11fe3cc0da835c58d72f45ba1051ddbe214f5` | Base `develop`; PR #6 de `feature/setup-app` já está integrado por este commit. |
| `autoflow-execucao` — `F:\dev\FIAP-POS-ARCH\autoflow-execucao-f4-05-foundation` | `feature/f4-05-execution-foundation-setup-app` | `97c645a0e175231cdf30e7124505678e6d0f7bc7` | Derivada da `feature/setup-app` de Bruno; PR #3 aberto para `develop`, base original `a2dd041a9b9a17c6617f011a762c1734fcf82ff9`. |

PR #124 e #125 no `autoflow` permanecem abertos. O trabalho técnico local não foi misturado a esses PRs. Depois que os PRs #5/#3 forem integrados, rebasear somente o delta desta fundação com `git rebase --onto <develop-atualizado> <SHA-base-acima> <branch-da-fundação>` nos dois serviços; o SHA-base exclui o trabalho original de Bruno e evita duplicar esses commits. Billing não precisa rebasear os commits de `setup-app`, já presentes em `develop`. Após #124/#125, aplicar a mesma estratégia à fundação de `autoflow` usando `fcd82396bc765f1213e9dab88247221c227ae367` como limite anterior ao delta técnico. Nenhum merge, cherry-pick, commit, push ou staging foi feito.

## Build e arquivos de aplicação

Os três serviços reaproveitam o Maven existente em `backend/`; não foi criada uma segunda pasta/projeto. Todos usam Java 21, Spring Boot parent 3.5.14, Maven Wrapper 3.9.15 (`.mvn/wrapper/maven-wrapper.properties`) e wrapper plugin 3.3.4. As versões de Maven no Dockerfile legado de cada serviço continuam em 3.9.9; os Dockerfiles e caminhos existentes foram preservados.

| Repositório | Entrada Fase 4 no projeto existente | Build / testes | Dockerfile existente |
| --- | --- | --- | --- |
| `autoflow-ordemservico` | `com.autoflow.fase4.atendimento.AtendimentoFase4Application` | `cd backend; .\mvnw.cmd -B -ntp "-Dspring.profiles.active=test" verify` | `backend/Dockerfile` |
| `autoflow-billing` | `com.autoflow.fase4.billing.BillingFase4Application` | `cd backend; .\mvnw.cmd -B -ntp "-Dspring.profiles.active=test" verify` | `backend/Dockerfile` |
| `autoflow-execucao` | `com.autoflow.fase4.execution.ExecutionFase4Application` | `cd backend; .\mvnw.cmd -B -ntp "-Dspring.profiles.active=test" verify`; emuladores: acrescentar `-Dautoflow.local.emulators=true` | `backend/Dockerfile` |

Portas HTTP internas declaradas em cada Dockerfile e usadas no profile local: Atendimento `8083`, Billing `8082` e Execution `8084`. Os processos locais usam essas mesmas portas no host. O Compose compartilhado não inicia nem publica os serviços Java; os manifests deverão publicar a porta interna correspondente.

Os POMs existentes mantêm JaCoCo (mínimo atual de 80% em linha e branch) e Failsafe. Os testes novos de Atendimento/Billing usam PostgreSQL Testcontainers; Execution verifica health e criação dos clientes AWS SDK v2 sem datasource. `LocalAwsEmulatorsIT` roda somente quando o parâmetro explícito `autoflow.local.emulators=true` é fornecido.

Os arquivos `backend/README.local.md` de cada serviço documentam execução individual. O frontend Angular permanece em `autoflow/frontend`; o Compose legado fica em `autoflow/docker-compose.yml`. O Compose de dependências F4 está em `autoflow/local/compose.yml` e não inicia aplicações Java nem Angular.

## Ambiente local validado / comandos

`local/compose.yml` contém somente PostgreSQL de Atendimento, PostgreSQL de Billing, ExtendDB compatível com DynamoDB e ElasticMQ. Volumes e rede têm nomes próprios da Fase 4. Publica portas no loopback `127.0.0.1` e não requer conta ou credenciais AWS reais. As imagens verificadas são PostgreSQL `16.16-alpine3.24`, ExtendDB `1.0.0` e ElasticMQ `1.7.1`, fixadas por digest no Compose. ExtendDB é a opção de desenvolvimento local indicada pela documentação AWS, distribuída sob Apache-2.0; seu modo de desenvolvimento é HTTP sem controle de acesso, por isso o Compose fica limitado a loopback. ElasticMQ implementa um subconjunto compatível com SQS; testes locais não comprovam todas as garantias, quotas ou condições operacionais da AWS ([AWS ExtendDB](https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/ExtendDB.Starting.html), [licença ExtendDB](https://github.com/awslabs/extenddb/blob/main/LICENSE), [ElasticMQ](https://github.com/softwaremill/elasticmq)).

```powershell
Copy-Item local/.env.example local/.env
docker compose --env-file local/.env -f local/compose.yml config
docker compose --env-file local/.env -f local/compose.yml up -d
docker compose --env-file local/.env -f local/compose.yml ps
```

| Recurso | Host → container | Persistência |
| --- | --- | --- |
| PostgreSQL Atendimento | `127.0.0.1:5433` → `5432` | `autoflow-f4-atendimento-postgres-data` |
| PostgreSQL Billing | `127.0.0.1:5434` → `5432` | `autoflow-f4-billing-postgres-data` |
| ExtendDB, protocolo compatível com DynamoDB | `127.0.0.1:8000` → `18080` | `autoflow-f4-dynamodb-data` |
| ElasticMQ, SQS compatível | `127.0.0.1:9324` → `9324` | `autoflow-f4-elasticmq-data` |

Atendimento usa database `autoflow_atendimento`; Billing usa `autoflow_billing`; database, usuário, senha, pool e migrations são independentes. F4 usa apenas `classpath:db/migration/fase4`, vazio nesta etapa; as migrations Fase 3 não são aplicadas às novas entradas. Execução não inicia PostgreSQL.

Filas lógicas e nomes físicos locais:

| Destino do contrato | Fila | DLQ |
| --- | --- | --- |
| `execution.commands` | `execution-commands` | `execution-commands-dlq` |
| `billing.commands` | `billing-commands` | `billing-commands-dlq` |
| `atendimento.events` | `atendimento-events` | `atendimento-events-dlq` |
| `billing.execution-facts` | `billing-execution-facts` | `billing-execution-facts-dlq` |

As filas locais configuram timeout de visibilidade de 30s, long polling padrão de 20s e DLQ após três recebimentos não excluídos. A suíte de Execution testa envio, recebimento, exclusão, redelivery, long polling, DLQ, envelope com `eventId`/`correlationId` e uma leitura/escrita DynamoDB via os mesmos SDK clients usados pelas aplicações.

## Profiles, variáveis e health

| Variável | Finalidade |
| --- | --- |
| `SPRING_PROFILES_ACTIVE` | Seleciona `local`, `test`, `homolog` ou `production`; a entrada Fase 4 usa `local` como profile padrão. |
| `ATENDIMENTO_DATABASE_URL`, `ATENDIMENTO_DATABASE_USERNAME`, `ATENDIMENTO_DATABASE_PASSWORD` | Acesso exclusivo ao Postgres de Atendimento; defaults locais apontam para `localhost:5433`. |
| `BILLING_DATABASE_URL`, `BILLING_DATABASE_USERNAME`, `BILLING_DATABASE_PASSWORD` | Acesso exclusivo ao Postgres de Billing; defaults locais apontam para `localhost:5434`. |
| `DYNAMODB_ENDPOINT` | Endpoint local obrigatório/configurado para o SDK do Execution; default `http://localhost:8000`. |
| `SQS_ENDPOINT` | Endpoint local obrigatório/configurado para o SDK SQS; default `http://localhost:9324`. |
| `AWS_REGION` | Região local default `us-east-1`; obrigatória em `homolog`/`production`. |
| `LOCAL_HEALTH_USERNAME`, `LOCAL_HEALTH_PASSWORD` | Credenciais fictícias de HTTP Basic para health local/test; defaults `local-health` / `local-health-only`. |
| `SERVER_PORT`, `DB_POOL_SIZE` | Porta e pool nos profiles implantados. |
| `NEW_RELIC_LICENSE_KEY`, `NEW_RELIC_REQUIRED` | A chave habilita o Java agent do Dockerfile existente; `true` exige a chave e encerra o processo quando ausente. Nunca preencher neste handoff. |
| `DEPLOYMENT_ENVIRONMENT`, `APP_OBSERVABILITY_HTTP_REQUEST_LOGGING_ENABLED` | Metadados/log HTTP existentes; requerem alinhamento com a instrumentação Fase 4. |

Variáveis do Compose em `local/.env.example` (valores fictícios): `ATENDIMENTO_DATABASE_NAME`, `ATENDIMENTO_DATABASE_USERNAME`, `ATENDIMENTO_DATABASE_PASSWORD`, `ATENDIMENTO_POSTGRES_PORT`; `BILLING_DATABASE_NAME`, `BILLING_DATABASE_USERNAME`, `BILLING_DATABASE_PASSWORD`, `BILLING_POSTGRES_PORT`; `DYNAMODB_PORT` e `SQS_PORT`. Copiar para `local/.env` antes de subir o Compose. Não reutilizar essas credenciais fora do ambiente local.

Em local/test, os clientes AWS usam credenciais exemplo estáticas e aceitam somente HTTP nos hosts locais permitidos; não usam `DefaultCredentialsProvider` e não recorrem à cadeia da máquina. Os novos perfis implantados usam provedor padrão do runtime/IAM, exigem região, não definem endpoint local nem credenciais fictícias. A segurança implantada da fundação nega as rotas até integrar a autenticação aprovada.

Health local/test (protegido por HTTP Basic):

- Atendimento: `http://localhost:8083/actuator/health/readiness` e `/actuator/health/liveness`; readiness inclui o PostgreSQL de Atendimento.
- Billing: `http://localhost:8082/actuator/health/readiness` e `/actuator/health/liveness`; readiness inclui o PostgreSQL de Billing.
- Execution: `http://localhost:8084/actuator/health/readiness` e `/actuator/health/liveness`; não depende de banco relacional.

Em `local` e `test`, readiness/liveness exigem HTTP Basic: com credenciais respondem `200`; sem autenticação respondem `401`. Em `homolog` e `production`, Actuator está desabilitado e as rotas, inclusive health, são negadas (`403`) até a integração de identidade. Antes do deploy, aplicação e infraestrutura precisam definir uma probe Kubernetes segura e validá-la em conjunto; não abrir health anonimamente nem adicionar exceções amplas aos manifests.

## Requisitos para infraestrutura

- RDS/credenciais: um banco, usuário, segredo e endpoint por serviço relacional; nunca compartilhar schema entre Atendimento e Billing. Execution requer DynamoDB próprio; nome da tabela, chaves, índices e capacidade seguem pendentes do primeiro caso de uso.
- IAM: role por workload/serviço e acesso least-privilege. Actions e ARNs DynamoDB dependem do modelo Execution; ações SQS por produtor/consumidor, acesso a DLQ e policy de redrive dependem dos consumers e fluxos efetivos. Nenhum conjunto de permissões foi validado na AWS nesta etapa.
- SQS: infraestrutura deve criar quatro destinos lógicos do contrato e respectivas DLQs/policies, mantendo os nomes físicos decididos com a aplicação. Local usa queues standard; FIFO/SNS não foram aprovados.
- API Gateway: contratos REST publicados ficam em `docs/contracts/fase-4/openapi/atendimento.yaml`, `billing.yaml` e `execution.yaml`; `shared.yaml` contém definições compartilhadas. Paths públicos, integração interna, autenticação e routing devem acompanhar os OpenAPI e a implementação.
- Containers: paths dos Dockerfiles estão na tabela de build. O Compose local não constrói aplicações Java. Confirmar com cada owner contexto de build/tag do ECR, usuário non-root e porta do container antes dos manifests.
- Probes: em local/test, health exige HTTP Basic; em homolog/production, Actuator e rotas estão desabilitados/negados. Readiness/liveness Kubernetes e sua exposição segura ainda precisam de decisão e validação conjunta antes do deploy; não expor endpoints de health anonimamente.
- Observabilidade: os Dockerfiles já copiam New Relic agent 9.5.0, e o entrypoint o ativa apenas com `NEW_RELIC_LICENSE_KEY`. `newrelic.yml` usa atualmente `app_name: autoflow-backend`; definir nomes independentes por serviço, ambiente, distributed tracing, logs/atributos e política de segredo em conjunto com o owner operacional. Configuração/ingestão New Relic não foi validada.
- Persistência: migrations Fase 4 pertencem a cada repositório; os schemas legados não devem ser copiados para Billing. Ainda não foram definidos tabelas, índices, chaves DynamoDB nem migração de dados históricos.

## Contratos: critérios para a implementação

Usar somente os contratos do PR #125 em `docs/contracts/fase-4`; não criar biblioteca runtime compartilhada. Durante a implementação por fatia, cobrir: `DEFERRED` não pode bloquear nova avaliação válida de fechamento pela deduplicação Inbox; Outbox com fan-out direto precisa controlar entrega por destino; schemas aditivos devem compatibilizar `additionalProperties: false`; endpoints internos precisam falhar fechados; solicitações adicionais em trânsito não podem congelar indevidamente a decisão comercial. Não há resolução preventiva desses pontos nesta fundação.

## Auditoria objetiva do legado

O backend legado `autoflow/backend` tem 449 arquivos Java principais e 129 arquivos de teste. Os serviços reaproveitados têm 465 arquivos principais cada: 459 no namespace legado e seis em `com.autoflow.fase4.*` (a aplicação, a configuração de segurança e quatro `package-info`; ainda não há classes de domínio ou casos de uso Fase 4). Após normalizar os namespaces, a comparação encontrou:

| Serviço | Testes Java | Caminhos de teste coincidentes com Fase 3 | Conteúdo idêntico após normalização |
| --- | ---: | ---: | ---: |
| Atendimento/OS | 116 | 114 | 97 |
| Billing | 130 | 128 | 109 |
| Execution | 118 | 114 | 97 |

Os entrypoints fazem component scan somente em `com.autoflow.fase4.atendimento`, `.billing` ou `.execution`. Atendimento e Billing importam explicitamente apenas o cliente SQS legado; Execution importa os clientes DynamoDB e SQS e exclui a autoconfiguração relacional. Controllers, services e repositórios legados permanecem empacotados, mas não são carregados pelos contextos Fase 4; rotas antigas `/servicos`, `/ordens-servico` e `/veiculos` responderam `404` nos containers locais. Atendimento e Billing conectaram exclusivamente aos próprios bancos; cada schema contém apenas `flyway_schema_history`. Execution não abre conexão relacional. Código legado inativo deverá ser removido incrementalmente nas atividades F4-03, F4-04 e F4-05, sem exclusão ampla nesta fundação.

## Validação final em 2026-12-02

**Maven (`verify`, profile `test`, sem variáveis/arquivos de credenciais AWS reais):**

| Serviço | Surefire | Failsafe | JaCoCo linhas / branches | Resultado |
| --- | --- | --- | --- | --- |
| Atendimento | 705: 704 testes legados e 1 teste de health Fase 4; 0 erros/falhas | 0 | 89,2% / 80,6%; gate aprovado | `BUILD SUCCESS` |
| Billing | 705: 704 legados e 1 teste de health Fase 4; 0 erros/falhas | 104: 1 aprovado, 103 erros de inicialização | 89,22% / 80,93%; gate aprovado antes de Failsafe | `BUILD FAILURE` |
| Execution | 705: 704 legados e 1 teste de health Fase 4; 0 erros/falhas | 3: 2 testes de emulador aprovados e 1 teste de persistência pulado por depender dos modos write/verify | 89,2% / 80,4%; gate aprovado | `BUILD SUCCESS` |

Os 103 erros Failsafe de Billing são preexistentes à fundação. Reproduzidos em worktree temporária no SHA exato de `develop`, `35d11fe3cc0da835c58d72f45ba1051ddbe214f5`: `AuthIT` falha ao iniciar o contexto legado porque `CustomUserDetailsService` depende de `ClienteAtivoPolicy`, que não é registrado; no verify completo, 704 testes Surefire passaram e 103 de 104 Failsafe falharam pelo mesmo contexto compartilhado (o teste restante passou). Na branch da fundação, os 705 testes Surefire — 704 legados e o teste de health Fase 4 — passaram; os mesmos 103 Failsafe falharam e o gate JaCoCo passou. Uma avaliação temporária de registro do policy no composition root legado avançou até revelar outro bean ausente, `ConsultarDisponibilidadeEstoqueUseCase`, exigido pelo fluxo legado de reparo adicional. A tentativa foi removida: completar esse contexto exigiria ativar componentes de OS/estoque que não pertencem à fronteira de Billing. O entrypoint Fase 4 segue isolado em `com.autoflow.fase4.billing`; o bloqueador deve ser tratado incrementalmente em F4-04 durante a extração e remoção do legado, sem ocultar testes nem ampliar o scan Fase 4. Os testes de persistência DynamoDB/SQS de Execution passaram em execuções separadas de escrita e verificação após reinício dos emuladores. As porcentagens de bundle JaCoCo são majoritariamente código Fase 3; na nova árvore Fase 4, somente a configuração de segurança entra no relatório (83,3% de linhas e sem branches). Não representam cobertura do domínio novo, que ainda não foi implementado.

**Docker e isolamento:** as três imagens construíram com os Dockerfiles existentes, que executam `mvn clean package -DskipTests` no build stage e copiam `backend/target/*.jar`; o Spring Boot Maven Plugin aponta para cada entrypoint Fase 4. Os resultados de teste vêm de `mvnw verify` executado separadamente, inclusive a falha Failsafe de Billing. Os containers iniciaram como usuário `autoflowuser`. Em `local`, readiness e liveness responderam `200`, health sem Basic `401`, e as rotas legadas `404`. A configuração do hostname DynamoDB `dynamodb-local` foi corrigida no allowlist do cliente de Execution após a primeira inicialização detectar a incompatibilidade; imagem e container foram reconstruídos e Execution passou a iniciar.

Em `production`, Atendimento, Billing e Execution iniciaram sem access key/secret e sem endpoints locais; os perfis negaram com `403` chamadas sem autenticação e com Basic às rotas e ao Actuator. Não foi feita chamada AWS. Pelo container de Execution, `ListQueues` no ElasticMQ retornou as oito filas configuradas; o endpoint ExtendDB foi alcançado (a prova HTTP não assinada recebeu `400`). As operações DynamoDB assinadas de create/put/get/delete e testes SQS por AWS SDK v2 passaram na suíte de emuladores contra a porta local publicada. `docker compose config --quiet` passou; os dois bancos reportaram databases e usuários distintos e apenas `flyway_schema_history`. Nenhum arquivo `target`, imagem exportada, log ou `.env` deve integrar os diffs; os artefatos Maven gerados foram restaurados/removidos após a medição.

Comandos usados no Windows, a partir do `backend/` de cada serviço:

```powershell
.\mvnw.cmd -B -ntp "-Dspring.profiles.active=test" verify
# Execution: acrescente também "-Dautoflow.local.emulators=true" para executar os testes dos emuladores.
```

A prova de persistência de Execution exige `-Dautoflow.local.persistence=write`, reinício dos containers locais e depois `-Dautoflow.local.persistence=verify`. `git diff --check` passou nos quatro worktrees após a revisão final.

## Confirmado e pendente

**Validado localmente:** Compose com PostgreSQL independente para Atendimento e Billing, ExtendDB e ElasticMQ; nomes de fila/DLQ, isolamento de persistência, inicialização dos três entrypoints e endpoints de health estão descritos acima e nos README técnicos dos serviços. Foram usados valores fictícios em `local/test`, portas e endpoints locais explícitos. A suíte de emuladores usou os mesmos AWS SDK v2 dos serviços. Execução Docker não exige reconstruir a imagem Java a cada edição quando o desenvolvedor roda o serviço por Maven/IDE; Compose inicia somente dependências.

**Pendência de validação/publicação:** o `verify` de Billing continua vermelho por 103 erros Failsafe legados já reproduzidos na baseline `develop` (`35d11fe3cc0da835c58d72f45ba1051ddbe214f5`), não por regressão da fundação. Nenhuma suíte foi desabilitada e os thresholds JaCoCo não foram reduzidos. A publicação de Billing deve acompanhar o tratamento incremental em F4-04; esse bloqueador não altera a elegibilidade técnica independente de Atendimento, Execution e do Compose no `autoflow`. Também permanecem pendentes a autenticação definitiva, IAM e ações/ARNs reais, tabela/chaves de Execution, persistências dos casos de uso, filas e DLQs na AWS, estratégia de probes implantadas, New Relic operacional, API Gateway e validação AWS.

**Frente de infraestrutura que Bruno pode iniciar independentemente:** preparar módulos Terraform, recursos de build/ECR por serviço, bancos e credenciais separados para Atendimento e Billing, estrutura de tabela/role DynamoDB de Execution a detalhar com o primeiro caso de uso, filas standard e DLQs a partir dos quatro destinos lógicos, skeleton de IAM refinável por consumer, manifests e pipelines por repositório, rotas API Gateway baseadas nos OpenAPI e integração operacional de New Relic. Nomes finais, schema/chaves, ações IAM, probes e validação operacional deverão ser sincronizados conforme a aplicação evoluir; nenhuma dessas atividades foi validada na AWS nesta sessão.

**Pendente:** integração dos PRs existentes por revisão posterior, remoção incremental do legado em F4-03/04/05, suíte de consumidores e primeira fatia distribuída F4-02, dados reais de casos de uso, integração de identidade e todas as validações AWS.
## Referências que a sessão documental deve revisar

Nenhum diagrama, ADR, RFC ou arquivo dos PRs documentais foi alterado aqui. Com a organização confirmada, revisar no fluxo documental: mapa de repositórios/ownership no README e contexto canônico; diagramas oficiais e seus índices para refletir `autoflow-ordemservico`, `autoflow-billing` e `autoflow-execucao`; referências de ownership em RFC-003, ADRs 003/005/006 e guia de requisitos Fase 4, se aplicáveis; índice/matriz de integração junto aos OpenAPI; contexto canônico `ai-assets/autoflow/`. A SPA permanece em `autoflow/frontend` e o Compose de dependências, em `autoflow/local/compose.yml`.
