# Recursos locais da Fase 4

Este Compose sobe somente dependências, sem imagens Java, monólito ou Angular. Para executar a baseline da Fase 3 e o Angular, use o Compose da raiz (`8081`, `5432` e `4200`); este ambiente publica recursos em `5433`, `5434`, `8000` e `9324`. Confira a disponibilidade das portas antes de iniciar.

## Preparar e iniciar

```powershell
Copy-Item local/.env.example local/.env
docker compose --env-file local/.env -f local/compose.yml config
docker compose --env-file local/.env -f local/compose.yml up -d
docker compose --env-file local/.env -f local/compose.yml ps
```

O arquivo `local/.env` contém apenas credenciais locais fictícias e é ignorado pelo Git. Para desenvolver um serviço, mantenha o Compose ativo e inicie somente seu backend pelo IntelliJ ou `mvnw.cmd spring-boot:run` no respectivo `backend/`. Não é necessário reconstruir imagens Java a cada alteração.

## Endpoints publicados

| Recurso | Host | Porta no container | Uso |
| --- | --- | ---: | --- |
| PostgreSQL Atendimento | `127.0.0.1` | `5432` | Host `5433`, database `autoflow_atendimento` |
| PostgreSQL Billing | `127.0.0.1` | `5432` | Host `5434`, database `autoflow_billing` |
| ExtendDB compatível com DynamoDB | `127.0.0.1` | `18080` | Host `8000`, endpoint `http://localhost:8000` |
| ElasticMQ SQS | `127.0.0.1` | `9324` | Host `9324`, endpoint `http://localhost:9324` |

Cada Postgres tem banco, usuário, senha e volume próprios. Os serviços relacionais aplicam somente migrations em `classpath:db/migration/fase4`; a pasta inicia vazia e não contém tabelas fictícias. Execution não inicia datasource relacional.

## Filas

Os destinos contratuais mantêm o nome lógico; ElasticMQ usa os nomes físicos compatíveis com SQS abaixo. Cada fila tem visibility timeout de 30 segundos, long polling padrão de 20 segundos e DLQ após três recebimentos sem exclusão.

| Destino lógico | Fila física | DLQ física |
| --- | --- | --- |
| `execution.commands` | `execution-commands` | `execution-commands-dlq` |
| `billing.commands` | `billing-commands` | `billing-commands-dlq` |
| `atendimento.events` | `atendimento-events` | `atendimento-events-dlq` |
| `billing.execution-facts` | `billing-execution-facts` | `billing-execution-facts-dlq` |

## Verificar e parar

```powershell
docker compose --env-file local/.env -f local/compose.yml ps
docker compose --env-file local/.env -f local/compose.yml logs --tail=100
docker compose --env-file local/.env -f local/compose.yml stop
```

`stop` preserva volumes e filas. Não use `down -v` em um workspace que possa conter estado que você queira manter. A compatibilidade do emulador cobre as operações exercitadas pela suíte; quotas, disponibilidade, durabilidade e garantias operacionais continuam diferentes dos serviços AWS.
