# Segurança e operação

**Status:** arquitetura-alvo aprovada; mecanismos de credencial, claims e identidade de workload permanecem pendentes de detalhamento técnico. F4-02 formalizará os contratos entre serviços.

## 1. Autenticação Lambda/JWT

```mermaid
sequenceDiagram
    actor Usuario as Usuário
    participant SPA as Angular SPA única
    participant Gateway as API Gateway
    participant Lambda as Lambda Auth/JWT reaproveitada
    participant OS as Atendimento/OS
    participant DB as Banco próprio de Atendimento
    participant Service as Serviço de negócio solicitado

    Usuario->>SPA: Informa credenciais
    SPA->>Gateway: Solicitação conceitual de autenticação
    Gateway->>Lambda: Invocação da função
    Lambda->>OS: REST interno autenticado para validar credenciais/identidade
    OS->>DB: Consulta somente o banco próprio
    DB-->>OS: Resultado de identidade sob autoridade de Atendimento
    OS-->>Lambda: Resultado conceitual de validação
    alt Identidade válida
        Lambda->>Lambda: Emite JWT de usuário
        Lambda-->>SPA: JWT
        SPA->>Gateway: Chamada de negócio com identidade de usuário
        Gateway->>Service: Encaminha chamada autenticada
        Service->>Service: Valida identidade e aplica autorização da operação
    else Credencial inválida
        Lambda-->>SPA: Autenticação recusada
    end
```

Atendimento é a autoridade de contas, credenciais, perfis e vínculos; a Lambda valida por contrato interno autenticado e não acessa diretamente qualquer banco de negócio. O JWT representa a identidade do usuário. Credenciais, assinatura, claims, rotação e revogação não são definidos neste diagrama.

## 2. Autorização e isolamento lógico por filial

```mermaid
flowchart LR
    Org[Uma organização]
    BranchA[Filial A]
    BranchB[Filial B]
    User[Usuário autenticado<br/>identidade de usuário]
    UserJWT[JWT de usuário<br/>claims exatos pendentes]
    Workload[Identidade do workload chamador<br/>própria por serviço e separada do JWT de usuário<br/>mecanismo técnico pendente]

    subgraph Services[Cada serviço de negócio aplica autorização própria]
        OS[Atendimento/OS<br/>OS exige filial<br/>mantém filiais e vínculos]
        BILL[Billing<br/>escopa operações comerciais à filial]
        EXEC[Execution<br/>escopa trabalho e estoque à filial]
    end

    OSDB[(Banco próprio Atendimento)]
    BillDB[(Banco próprio Billing)]
    ExecDB[(Banco próprio Execution)]

    Org --> BranchA
    Org --> BranchB
    User --> UserJWT
    UserJWT -->|requisição com contexto de filial| OS
    UserJWT -->|requisição com contexto de filial| BILL
    UserJWT -->|requisição com contexto de filial| EXEC
    Workload -.->|identidade técnica independente| OS
    Workload -.->|identidade técnica independente| BILL
    Workload -.->|identidade técnica independente| EXEC
    OS -->|autorização e filtro próprio| OSDB
    BILL -->|autorização e filtro próprio| BillDB
    EXEC -->|autorização e filtro próprio| ExecDB
```

Há uma organização com múltiplas filiais. Atendimento mantém cadastros de filial e vínculos de autorização; cada serviço valida a filial para suas operações e filtra seus próprios dados. Estoque é por filial; toda OS exige filial; clientes e veículos são globais. O frontend não é fronteira de segurança. O diagrama não especifica header, claim, token de serviço ou protocolo de workload: identidade de usuário e identidade de workload são separadas, com mecanismos ainda pendentes.

## 3. CI/CD independente por serviço

```mermaid
flowchart LR
    subgraph Shared[Plataforma compartilhada reaproveitada da Fase 3]
        EKS[EKS compartilhado<br/>não exclusivo por serviço]
        Observability[Observabilidade compartilhada<br/>configuração/evidência conforme ambiente]
    end

    subgraph OSDelivery[Entrega independente — Atendimento/OS]
        OSRepo[autoflow-ordemservico<br/>Atendimento/OS]
        OSCI[Pipeline próprio<br/>build, testes e qualidade]
        OSArtifact[Artefato próprio]
        OSRepo --> OSCI --> OSArtifact
    end

    subgraph BillDelivery[Entrega independente — Billing]
        BillRepo[autoflow-billing<br/>Orçamento/Cobrança]
        BillCI[Pipeline próprio<br/>build, testes e qualidade]
        BillArtifact[Artefato próprio]
        BillRepo --> BillCI --> BillArtifact
    end

    subgraph ExecDelivery[Entrega independente — Execution]
        ExecRepo[autoflow-execucao<br/>Diagnóstico/Execução]
        ExecCI[Pipeline próprio<br/>build, testes e qualidade]
        ExecArtifact[Artefato próprio]
        ExecRepo --> ExecCI --> ExecArtifact
    end

    OSArtifact -.->|deploy próprio após gates e F4-16| EKS
    BillArtifact -.->|deploy próprio após gates e F4-16| EKS
    ExecArtifact -.->|deploy próprio após gates e F4-16| EKS
    EKS -.->|telemetria por serviço| Observability
```

Cada serviço tem repositório, pipeline, artefato, configuração, migrations e deploy independentes, sem exigir cluster, VPC ou conta exclusivos. Pull requests executam build, testes e qualidade sem credenciais de deploy; operações que dependem da AWS aguardam os gates e a validação F4-16. O desenho não fixa ferramenta, registry, credencial ou topologia de ambientes.

O desenvolvimento da aplicação também mantém o frontend Angular e o monólito legado da Fase 3 em [`autoflow`](https://github.com/autoflow-fiap/autoflow), e a autenticação/JWT em [`autoflow-lambda`](https://github.com/autoflow-fiap/autoflow-lambda). A trilha de infraestrutura cobre Terraform, AWS, RDS/DynamoDB/SQS, Kubernetes/EKS, API Gateway, IAM/secrets, padrões de CI/CD e quality gates, proteção de branches/deploy e operação da observabilidade; seus repositórios incluem [`autoflow-infra`](https://github.com/autoflow-fiap/autoflow-infra) e [`autoflow-db`](https://github.com/autoflow-fiap/autoflow-db). Os pipelines próprios são mantidos nos repositórios de aplicação; o ownership específico de recursos de persistência F4 ainda será delimitado. Instrumentação na aplicação e configuração operacional de observabilidade exigem colaboração. Esta divisão não afirma que pipelines F4, serviços ou recursos AWS já estejam implantados.

## Referências

- [ADR-010 — identidade e isolamento por filial](../../adr/ADR-010-identidade-e-isolamento-filial.md).
- [ADR-002 — Kubernetes e Terraform](../../adr/ADR-002-adocao-kubernetes-terraform.md), [RFC-003](../../rfc/RFC-003-microsservicos-fase-4.md) e [requisitos funcionais](../../requisitos-funcionais-fase-4.md).
