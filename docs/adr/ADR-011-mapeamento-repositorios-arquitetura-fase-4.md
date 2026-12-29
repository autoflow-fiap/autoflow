# ADR-011 — Mapeamento dos repositórios ativos da Fase 4

- **Status:** Aceita pelo time.
- **Data:** 28/12/2026.
- **Escopo:** aplicação das três fronteiras de negócio aprovadas aos repositórios existentes e enquadramento do repositório legado de OS.
- **RFC relacionada:** [RFC-003 — arquitetura e integração dos microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- **Complementa:** [ADR-003 — fronteiras dos microsserviços](ADR-003-fronteiras-microsservicos-fase-4.md) e [ADR-006 — coordenador em Atendimento/OS](ADR-006-coordenador-no-atendimento-os.md).

## Contexto

As fronteiras de Atendimento/OS, Orçamento/Cobrança e Diagnóstico/Execução e a hospedagem do coordenador da Saga em Atendimento/OS já foram aprovadas. O workspace também contém `autoflow-ordemservico`, um repositório legado cujo nome pode ser confundido com o serviço ativo.

O PR #130 foi integrado à `develop` de `autoflow` em 28/12/2026, com checks aprovados conforme a evidência informada pelo time. A branch atual contém o frontend Angular e código de Atendimento/OS, incluindo o coordenador e componentes de Outbox/Inbox/checkpoints. O merge e os checks não comprovam, por si, uma fatia distribuída aderente aos contratos ou um deploy operacional.

## Decisão

- `autoflow` é o repositório ativo de Atendimento/OS, do coordenador interno da Saga e do frontend Angular.
- `autoflow-billing` é o repositório ativo de Orçamento e Cobrança.
- `autoflow-execucao` é o repositório ativo de Diagnóstico, Estoque e Execução.
- `autoflow-ordemservico` fica fora da arquitetura ativa. Seu histórico é preservado; esta decisão não determina exclusão, migração de dados ou incorporação de seu código.
- `autoflow-infra`, `autoflow-db` e `autoflow-lambda` continuam sendo repositórios de plataforma, infraestrutura de persistência e autenticação, respectivamente. `ai-assets` permanece repositório interno de contexto e especificações, sem dependência de runtime.

Esta decisão fixa o mapeamento dos repositórios e não altera regras funcionais, ownership de dados, os dez estados globais ou a arquitetura de Saga aprovada nas ADRs anteriores.

## Justificativa e alternativas consideradas

O mapeamento usa os três repositórios de aplicação existentes que correspondem às fronteiras aprovadas e evita manter dois repositórios de Atendimento/OS como implementações ativas concorrentes. O PR #130 fornece evidência de que a implementação do coordenador está no `autoflow`.

| Alternativa | Resultado | Consequência |
|---|---|---|
| `autoflow` como Atendimento/OS; Billing e Execution em seus repositórios atuais | Aceita | Alinha a arquitetura aprovada à implementação já integrada e mantém uma única fronteira ativa de Atendimento/OS. |
| `autoflow-ordemservico` como Atendimento/OS ativo | Não selecionada | Contradiz a localização do coordenador e a evidência integrada em `autoflow`; exigiria outro plano de migração e integração. |
| Manter os dois repositórios de OS como serviços ativos | Não selecionada | Criaria ownership e deploy concorrentes para a mesma fronteira. |

## Consequências e limites

- RFCs, diagramas, contratos e cards devem referenciar `autoflow`, `autoflow-billing` e `autoflow-execucao` como os três repositórios ativos de aplicação.
- `autoflow-ordemservico` pode continuar acessível como histórico; nenhuma remoção ou alteração remota é autorizada por esta ADR.
- A implementação integrada pelo PR #130 ainda precisa ser reconciliada com contratos e serviços. O estado de desenvolvimento local, checks de PR e arquitetura aprovada são evidências distintas.
- Esta ADR não escolhe formatos de payload, endpoints, identidade técnica entre workloads, produtos de pagamento ou recursos AWS.

## Referências

- [RFC-003 — arquitetura e integração dos microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [PR #130 — merge em `develop`](https://github.com/autoflow-fiap/autoflow/pull/130).
- [ADR-003 — fronteiras dos microsserviços](ADR-003-fronteiras-microsservicos-fase-4.md).
- [ADR-006 — coordenador hospedado em Atendimento/OS](ADR-006-coordenador-no-atendimento-os.md).
