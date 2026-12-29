# Arquitetura-alvo aprovada

**Status:** fronteiras e responsabilidades da arquitetura-alvo aprovadas; a fundação local está em validação complementar e a operação AWS permanece pendente. As setas representam relações lógicas. F4-02 formalizará os contratos e os mecanismos concretos.

## 1. C4 — contexto

```mermaid
flowchart LR
    Cliente[Cliente]
    Atendente[Atendente autorizado por filial]
    Mecanico[Mecânico autorizado por filial]
    SPA[Angular SPA única]
    Gateway[API Gateway existente<br/>reaproveitamento condicionado]
    Auth[Lambda de autenticação e JWT<br/>reaproveitada]

    subgraph AutoFlow[AutoFlow — três serviços de negócio]
        OS[Atendimento/OS<br/>autoridade global da OS<br/>Saga como módulo interno]
        Billing[Billing<br/>autoridade comercial e financeira]
        Execution[Execution<br/>autoridade operacional e de estoque]
    end

    MP[Mercado Pago<br/>sistema externo]
    NR[New Relic existente<br/>reaproveitamento condicionado]
    Messaging[Mensageria assíncrona<br/>componente lógico<br/>SQS Standard direto: preferência condicionada]

    Cliente --> SPA
    Atendente --> SPA
    Mecanico --> SPA
    SPA -->|REST síncrono| Gateway
    Gateway -->|REST de negócio| OS
    Gateway -->|REST de negócio| Billing
    Gateway -->|REST de negócio| Execution
    Gateway -->|autenticação| Auth
    Auth -->|REST interno autenticado<br/>validação de identidade| OS
    OS -->|REST síncrono quando resposta imediata é necessária| Billing
    OS -.->|comandos assíncronos| Messaging
    Messaging -.->|encaminhamento lógico| Billing
    Messaging -.->|encaminhamento lógico| Execution
    Billing ==>|fatos comerciais confirmados| Messaging
    Execution ==>|fatos operacionais confirmados| Messaging
    Messaging ==>|fatos confirmados| OS
    Billing -->|integração de pagamento exclusiva| MP
    OS -.->|telemetria| NR
    Billing -.->|telemetria| NR
    Execution -.->|telemetria| NR
```

O contrato autenticado da Lambda termina em Atendimento; não há acesso da Lambda ao banco. A chamada REST a Billing representa consultas que precisam de resposta imediata, em especial a consulta financeira autoritativa antes da entrega reparada. Comandos e fatos de Saga passam pelo componente lógico de mensageria. SQS Standard direto é preferência condicionada, não seleção validada; os conectores não fixam endpoints, payloads, quantidade ou nomes de filas, roteamento nem topologia física. Checkout Pro Orders é apenas preferência condicionada para avaliação, não seleção técnica final.

## 2. C4 — containers

```mermaid
flowchart TB
    User[Cliente ou atendente]
    SPA[Angular SPA única<br/>cliente web reaproveitado]
    APIGW[API Gateway<br/>recurso compartilhado existente]
    AUTH[Lambda Auth/JWT<br/>função reaproveitada]

    subgraph EKS[EKS compartilhado — workloads de aplicação]
        OS[Atendimento/OS<br/>serviço de negócio<br/>inclui módulo Saga e Outbox/Inbox simples]
        BILL[Billing<br/>serviço de negócio<br/>inclui Outbox/Inbox simples]
        EXEC[Execution<br/>serviço de negócio<br/>inclui Outbox/Inbox simples]
    end

    Messaging[Mensageria assíncrona<br/>componente lógico compartilhado<br/>SQS Standard direto: preferência condicionada]

    subgraph Managed[AWS — recursos gerenciados propostos, fora do EKS]
        PGOS[(PostgreSQL Atendimento<br/>preferência condicionada)]
        PGBILL[(PostgreSQL Billing<br/>preferência condicionada)]
        DDB[(DynamoDB Execution<br/>preferência condicionada)]
    end

    MP[Mercado Pago<br/>integração externa]
    NR[New Relic existente<br/>reaproveitamento condicionado]

    User --> SPA
    SPA -->|REST síncrono| APIGW
    APIGW -->|rotas de negócio| OS
    APIGW -->|rotas de negócio| BILL
    APIGW -->|rotas de negócio| EXEC
    APIGW --> AUTH
    AUTH -->|REST interno autenticado| OS

    OS -->|somente banco próprio| PGOS
    BILL -->|somente banco próprio| PGBILL
    EXEC -->|somente banco próprio| DDB

    OS -.->|comando assíncrono| Messaging
    Messaging -.->|encaminhamento lógico| BILL
    Messaging -.->|encaminhamento lógico| EXEC
    BILL ==>|fato comercial confirmado| Messaging
    EXEC ==>|fato operacional confirmado| Messaging
    Messaging ==>|fato confirmado| OS
    BILL -->|integração externa| MP

    OS -.->|observabilidade| NR
    BILL -.->|observabilidade| NR
    EXEC -.->|observabilidade| NR
```

O EKS contém somente os workloads dos três serviços. PostgreSQL e DynamoDB são representados como recursos gerenciados separados, fora do limite do cluster; as tecnologias são preferências condicionadas, não validação ou provisionamento AWS. Mensageria aparece somente como componente lógico compartilhado; SQS Standard direto é preferência condicionada, sem fixar quantidade ou nomes de filas, roteamento, fan-out ou topologia física. Não foi aprovada uma fila durável central por OS nem SNS.

Atendimento mantém o estado global e a Saga; Billing mantém orçamento, congelamento, obrigação e pagamento; Execution mantém diagnóstico, estoque por filial, trabalho e evidências. Cada serviço acessa apenas sua persistência própria. Mercado Pago é externo e Billing é o único serviço que o integra.

## 3. Infraestrutura AWS proposta

```mermaid
flowchart LR
    SPA[Angular SPA única<br/>hospedagem não fixada neste desenho]
    MP[Mercado Pago<br/>externo ao AutoFlow]
    NR[New Relic existente<br/>reaproveitamento condicionado<br/>observabilidade externa]

    subgraph AWS[AWS — arquitetura-alvo conceitual; validação operacional adiada]
        APIGW[API Gateway<br/>plataforma compartilhada existente]
        AUTH[Lambda Auth/JWT<br/>reaproveitada; contrato com Atendimento]

        subgraph VPC[VPC e plataforma compartilhada reaproveitadas da Fase 3]
            subgraph EKS[EKS compartilhado — somente workloads]
                OS[Atendimento/OS<br/>deploy próprio]
                BILL[Billing<br/>deploy próprio]
                EXEC[Execution<br/>deploy próprio]
            end
        end

        PGOS[(PostgreSQL Atendimento<br/>preferência condicionada<br/>recurso exclusivo do serviço)]
        PGBILL[(PostgreSQL Billing<br/>preferência condicionada<br/>recurso exclusivo do serviço)]
        DDB[(DynamoDB Execution<br/>preferência condicionada<br/>recurso exclusivo do serviço)]
    end

    SPA -->|REST síncrono| APIGW
    APIGW -->|rotas de negócio| OS
    APIGW -->|rotas de negócio| BILL
    APIGW -->|rotas de negócio| EXEC
    APIGW --> AUTH
    AUTH -->|REST interno autenticado; sem acesso ao banco| OS

    OS -->|acesso próprio| PGOS
    BILL -->|acesso próprio| PGBILL
    EXEC -->|acesso próprio| DDB
    OS -.->|comandos assíncronos lógicos| BILL
    OS -.-> EXEC
    BILL ==>|fatos comerciais confirmados| OS
    EXEC ==>|fatos operacionais confirmados| OS
    BILL <-->|integração externa exclusiva| MP

    OS -.->|telemetria| NR
    BILL -.->|telemetria| NR
    EXEC -.->|telemetria| NR
```

O desenho reaproveita a plataforma declarada na Fase 3, sujeita à compatibilidade com os limites dos serviços. Recursos exclusivos por serviço não implicam cluster, VPC ou conta AWS exclusivos. Bancos e mensageria não são containers do EKS. Mensageria é apresentada apenas como componente lógico, sem recurso ou topologia física; SQS Standard direto permanece preferência condicionada. O diagrama não afirma estado implantado, disponibilidade, custo, permissão ou configuração final; essas validações permanecem adiadas.

## 4. Repositórios e ownership

```mermaid
flowchart TB
    subgraph Existing[Repositórios existentes — frontend, baseline e plataforma]
        Infra[autoflow-infra<br/>plataforma compartilhada de implantação<br/>Terraform, EKS, API Gateway e observabilidade]
        DB[autoflow-db<br/>infraestrutura de persistência<br/>ownership específico F4 a delimitar]
        Lambda[autoflow-lambda<br/>autenticação e emissão JWT<br/>reuso sujeito ao contrato F4]
    end

    subgraph ServiceRepos[Repositórios existentes dos serviços Fase 4]
        OSRepo[autoflow<br/>Atendimento/OS e coordenador interno da Saga]
        BillRepo[autoflow-billing<br/>Orçamento, decisões comerciais e cobrança]
        ExecRepo[autoflow-execucao<br/>Diagnóstico, catálogo, estoque e execução]
    end

    LegacyOS[autoflow-ordemservico<br/>fora da arquitetura ativa<br/>histórico preservado]

    Docs[Referência oficial: guia, RFC e diagramas Fase 4]
    Platform[Plataforma compartilhada<br/>compatibilidade e validação AWS pendentes]
    F3Database[Banco e modelo relacional da aplicação Fase 3<br/>baseline preservada]
    OSResources[Ownership exclusivo Atendimento<br/>código, persistência, schema, configuração,<br/>permissões, pipeline, artefato e deploy]
    BillResources[Ownership exclusivo Billing<br/>código, persistência, schema, configuração,<br/>permissões, pipeline, artefato e deploy]
    ExecResources[Ownership exclusivo Execution<br/>código, persistência, schema, configuração,<br/>permissões, pipeline, artefato e deploy]

    AutoFlow --> Docs
    Infra --> Platform
    Lambda -->|função reaproveitada por contrato| Platform
    DB --> F3Database

    Docs -.->|documentação normativa| OSRepo
    Docs -.->|documentação normativa| BillRepo
    Docs -.->|documentação normativa| ExecRepo
    OSRepo --> OSResources
    BillRepo --> BillResources
    ExecRepo --> ExecResources
    OSResources -->|usa, sem possuir a plataforma| Platform
    BillResources -->|usa, sem possuir a plataforma| Platform
    ExecResources -->|usa, sem possuir a plataforma| Platform
```

Os três repositórios ativos de serviços já existem e a nomenclatura está confirmada. `autoflow-ordemservico` está fora da arquitetura ativa; seu histórico permanece preservado. Cada serviço ativo mantém seu código, dados, migrations, contratos, testes, imagem e ciclo de entrega; `autoflow` também mantém a SPA Angular e o coordenador interno da Saga. `autoflow-infra` mantém a plataforma compartilhada de implantação. `autoflow-db` mantém infraestrutura de persistência, mas a divisão específica de ownership dos recursos F4 será delimitada durante a implementação. A organização não altera os limites de negócio nem presume que os serviços estejam completos ou implantados.

| Repositório | Papel confirmado |
|---|---|
| [autoflow](https://github.com/autoflow-fiap/autoflow) | Atendimento/OS, identidade de negócio e coordenador interno da Saga. |
| [autoflow-billing](https://github.com/autoflow-fiap/autoflow-billing) | Orçamentos, decisões comerciais, cobrança e pagamento. |
| [autoflow-execucao](https://github.com/autoflow-fiap/autoflow-execucao) | Diagnóstico, catálogo, estoque e execução. |
| [autoflow-infra](https://github.com/autoflow-fiap/autoflow-infra) | Plataforma compartilhada de implantação e operação. |
| [autoflow-db](https://github.com/autoflow-fiap/autoflow-db) | Infraestrutura de persistência; ownership específico dos recursos F4 a delimitar. |
| [autoflow-lambda](https://github.com/autoflow-fiap/autoflow-lambda) | Autenticação e emissão JWT; no baseline F3 consulta DynamoDB por HMAC, enquanto o alvo F4 usa contrato autenticado com Atendimento. |
| [ai-assets](https://github.com/macalsr/ai-assets) | Contexto e especificações internas de IA; não é dependência de runtime dos produtos. |

Na fundação local preparada, Atendimento usa a porta 8083 e PostgreSQL local na 5433; Billing, 8082 e PostgreSQL na 5434; Execution, 8084 e ExtendDB na 8000; ElasticMQ atende a mensageria local na 9324. Essa preparação passou por verificações iniciais de conectividade, inicialização, persistência e mensageria; builds Docker e a verificação Maven seguem em validação complementar. A configuração é local e não comprova implementação funcional completa ou estado implantado na AWS.

## Referências

- [RFC-003](../../rfc/RFC-003-microsservicos-fase-4.md), [ADR-003](../../adr/ADR-003-fronteiras-microsservicos-fase-4.md), [ADR-009](../../adr/ADR-009-persistencia-integracao-pagamento.md) e [ADR-010](../../adr/ADR-010-identidade-e-isolamento-filial.md).
- [ADR-011 — mapeamento dos repositórios ativos da Fase 4](../../adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md).
- [Baseline Fase 3](../../architecture.md).
