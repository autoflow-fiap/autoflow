# Arquitetura-alvo proposta

**Status:** proposta da Fase 4 derivada de decisões aprovadas; implementação e validação operacional AWS pendentes. As setas representam relações lógicas. F4-02 formalizará os contratos e os mecanismos concretos.

## 1. C4 — contexto

```mermaid
flowchart LR
    Cliente[Cliente]
    Atendente[Atendente autorizado por filial]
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

    Cliente --> SPA
    Atendente --> SPA
    SPA -->|REST síncrono| Gateway
    Gateway -->|REST de negócio| OS
    Gateway -->|REST de negócio| Billing
    Gateway -->|REST de negócio| Execution
    Gateway -->|autenticação| Auth
    Auth -->|REST interno autenticado<br/>validação de identidade| OS
    OS -->|REST síncrono quando resposta imediata é necessária| Billing
    OS -.->|comandos assíncronos| Billing
    OS -.->|comandos assíncronos| Execution
    Billing ==>|fatos comerciais confirmados| OS
    Execution ==>|fatos operacionais confirmados| OS
    Billing -->|integração de pagamento exclusiva| MP
    OS -.->|telemetria| NR
    Billing -.->|telemetria| NR
    Execution -.->|telemetria| NR
```

O contrato autenticado da Lambda termina em Atendimento; não há acesso da Lambda ao banco. A chamada REST a Billing representa consultas que precisam de resposta imediata, em especial a consulta financeira autoritativa antes da entrega reparada. Comandos e fatos de Saga são assíncronos. Os conectores não fixam endpoints, payloads nem topologia de filas. Checkout Pro Orders é apenas preferência condicionada para avaliação, não seleção técnica final.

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

    OS -.->|comando assíncrono| BILL
    OS -.->|comando assíncrono| EXEC
    BILL ==>|fato comercial confirmado| OS
    EXEC ==>|fato operacional confirmado| OS
    BILL -->|integração externa| MP

    OS -.->|observabilidade| NR
    BILL -.->|observabilidade| NR
    EXEC -.->|observabilidade| NR
```

O EKS contém somente os workloads dos três serviços. PostgreSQL e DynamoDB são representados como recursos gerenciados separados, fora do limite do cluster; as tecnologias são preferências condicionadas, não validação ou provisionamento AWS. SQS Standard direto continua preferência inicial condicionada, mas não aparece como topologia física: filas, roteamento e fan-out ainda não foram definidos. Não foi aprovada uma fila durável central por OS nem SNS.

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

O desenho reaproveita a plataforma declarada na Fase 3, sujeita à compatibilidade com os limites dos serviços. Recursos exclusivos por serviço não implicam cluster, VPC ou conta AWS exclusivos. Bancos e mensageria não são containers do EKS. O diagrama não afirma estado implantado, disponibilidade, custo, permissão ou configuração final; essas validações permanecem adiadas. A preferência inicial por SQS Standard direto não fixa recursos ou topologia física.

## 4. Repositórios e ownership

```mermaid
flowchart TB
    subgraph Existing[Repositórios existentes — baseline e plataforma compartilhada]
        AutoFlow[autoflow<br/>SPA Angular e documentação oficial<br/>baseline do backend Fase 3 preservada]
        Infra[autoflow-infra<br/>Terraform da plataforma compartilhada<br/>VPC/EKS, API Gateway e observabilidade]
        DB[autoflow-db<br/>Terraform e modelo de dados da Fase 3<br/>papel futuro de provisionamento não presumido]
        Lambda[autoflow-lambda<br/>Lambda Auth/JWT reaproveitada]
    end

    subgraph ServiceRepos[Repositórios independentes da Fase 4 — nomes ainda não fixados]
        OSRepo[Repositório Atendimento/OS]
        BillRepo[Repositório Billing]
        ExecRepo[Repositório Execution]
    end

    Docs[Referência oficial: guia, RFC e diagramas Fase 4]
    Platform[Plataforma compartilhada<br/>compatibilidade e validação AWS pendentes]
    F3Database[Banco e modelo relacional da aplicação Fase 3<br/>baseline preservada]
    OSResources[Ownership exclusivo Atendimento<br/>código, persistência, schema, configuração,<br/>permissões, pipeline, artefato e deploy]
    BillResources[Ownership exclusivo Billing<br/>código, persistência, schema, configuração,<br/>permissões, pipeline, artefato e deploy]
    ExecResources[Ownership exclusivo Execution<br/>código, persistência, schema, configuração,<br/>permissões, pipeline, artefato e deploy]

    AutoFlow --> Docs
    Infra --> Platform
    Lambda -->|função reaproveitada| Platform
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

Os nomes dos três novos repositórios não são definidos por este desenho. Cada serviço mantém seus próprios dados e ciclo de entrega; a plataforma de ambiente pode ser compartilhada. `autoflow-db` e os demais repositórios existentes continuam documentando baseline/configuração da Fase 3 até mudanças autorizadas. O mapa não determina como o provisionamento final de cada recurso será distribuído entre repositórios.

## Referências

- [RFC-003](../../rfc/RFC-003-microsservicos-fase-4.md), [ADR-003](../../adr/ADR-003-fronteiras-microsservicos-fase-4.md), [ADR-009](../../adr/ADR-009-persistencia-integracao-pagamento.md) e [ADR-010](../../adr/ADR-010-identidade-e-isolamento-filial.md).
- [Baseline Fase 3](../../architecture.md).
