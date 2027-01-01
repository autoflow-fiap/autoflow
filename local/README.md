# Ambiente integrado local da Fase 4

O Compose sobe Atendimento, Billing e Execution em processos separados, com bancos independentes, ElasticMQ e ExtendDB compatível com DynamoDB. Todos os endpoints e credenciais são locais; o profile `local` cria a tabela de Execution no emulador. Nenhum frontend ou recurso AWS é necessário.

## Preparar e iniciar

Na raiz desta worktree:

```powershell
Copy-Item local/.env.example local/.env
docker compose --env-file local/.env -f local/compose.yml config
docker compose --env-file local/.env -f local/compose.yml up -d --build
docker compose --env-file local/.env -f local/compose.yml ps
```

As variáveis de contexto do arquivo `.env` apontam Billing e Execution para as worktrees `feature/f4-02-first-vertical-flow`. Os serviços ficam em Atendimento `http://localhost:8082`, Billing `http://localhost:8083` e Execution `http://localhost:8084`; PostgreSQL Atendimento/Billing em `5433`/`5434`, ExtendDB em `8000` e ElasticMQ em `9324`.

## Teste distribuído

Com os três serviços saudáveis:

```powershell
python local/test_first_vertical_flow.py
```

O teste abre a OS com `Idempotency-Key`, aguarda Execution persistir o diagnóstico e publicar o evento, conclui o diagnóstico pelo endpoint F4, espera Billing persistir/publicar o orçamento e confirma `AGUARDANDO_APROVACAO`. Também reentrega mensagens para verificar Inbox/idempotência e envia um evento `diagnosis.started` atrasado para comprovar que a OS não regride. Ele consulta os bancos e o documento local de Execution para conferir que cada serviço persiste seu próprio estado.

O fluxo valida que a `filialId` recebida corresponde à identidade persistida da OS em cada serviço. A autorização completa do usuário para atuar na filial ainda é pendência de F4-07; este ambiente e seus testes não comprovam essa autorização e não representam prontidão para produção.

## Filas

| Fila física | Produtor e consumidor |
| --- | --- |
| `execution-commands` | Atendimento → Execution |
| `billing-commands` | Atendimento → Billing |
| `atendimento-events` | Execution/Billing → Atendimento |
| `billing-execution-facts` | Reservada para fluxos posteriores da Fase 4 |

## Parar

```powershell
docker compose --env-file local/.env -f local/compose.yml stop
```

`stop` preserva volumes e filas. Não use `down -v` em um workspace que possa conter estado local que você queira manter.
