# RFC-003 — Arquitetura e integração dos microsserviços da Fase 4

- **Estado:** arquitetura e fronteiras aprovadas; mapeamento dos repositórios registrado na ADR-011; PR #130 integrado a `develop`; alinhamento contratual e completude funcional distribuída permanecem pendentes. Validação AWS e escolhas técnicas condicionadas continuam pendentes.
- **Criada em:** 22/11/2026.
- **Consolidada em:** 02/12/2026.
- **Atualizada em:** 28/12/2026.
- **Origem:** [F4-01 no Trello](https://trello.com/c/dg5ozfVf).
- **Regras funcionais:** [AutoFlow — regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).

## 1. Contexto e problema

A Fase 3 entrega uma aplicação única com backend Java/Spring Boot, Angular, Lambda, Terraform, Kubernetes, API Gateway e observabilidade New Relic. A Fase 4 exige decomposição em ao menos três serviços independentes, com dados próprios, consistência distribuída, testes e entrega independente.

As fronteiras de negócio, o ciclo funcional da OS, as Sagas e algumas preferências de tecnologia foram aprovadas pelo time. Esta RFC consolida o contexto e os trade-offs. A fundação local foi preparada, mas ainda não publicada e em validação complementar; a implementação funcional completa, a escolha final de produtos condicionados e a validação AWS permanecem pendentes.

## 2. Requisitos e restrições

- Três microsserviços de negócio: Atendimento/OS, Orçamento/Cobrança (Billing) e Diagnóstico/Execução (Execution).
- Nenhum serviço acessa diretamente o banco de outro; cada serviço possui dados, schema, pipeline e artefato sob seu ownership.
- Saga orquestrada no módulo de Atendimento/OS, com checkpoints duráveis e recuperação idempotente.
- Dez marcos globais da OS; fatos comerciais e operacionais permanecem nos respectivos serviços.
- Congelamento comercial por transação local em Billing, com closureId estável, obrigação única e Outbox persistidos atomicamente.
- Não criar fila durável central por OS, event sourcing ou engine genérico de Saga/replay.
- Uma organização com múltiplas filiais e autorização lógica por filial.
- Dados legados descartáveis; bancos novos e limpos; Angular e componentes da Fase 3 são reaproveitados onde compatíveis.
- Validação operacional AWS adiada. Preferências AWS não representam recursos, permissões ou operação confirmados.
- Entrega prevista para 19/01/2027; congelamento funcional pretendido em 11/01 e estabilização de 12/01 a 18/01.

## 3. Arquitetura aprovada

| Serviço | Responsabilidade e autoridade |
|---|---|
| Atendimento/OS | Abertura e histórico global da OS, dez marcos, acompanhamento, filial, coordenação da Saga e entrega física. |
| Billing | Orçamentos, revisões e decisões comerciais, valores autorizados, congelamento, obrigação financeira única, pagamentos e reconciliação. |
| Execution | Diagnóstico, catálogo e preços de referência, estoque por filial, trabalhos físicos e evidências operacionais. |

A separação mantém a cobrança junto aos orçamentos e o estoque junto à execução. Serviços adicionais de Pagamento ou Estoque não foram selecionados. Atendimento/OS mantém o estado global sem assumir os fatos financeiros ou operacionais dos demais serviços.

### Repositórios e fundação local — atualização de estado em 02/12/2026

A organização dos repositórios existentes foi confirmada sem alterar as fronteiras de negócio desta RFC. [`autoflow`](https://github.com/autoflow-fiap/autoflow) é Atendimento/OS, hospeda o coordenador interno da Saga e mantém a SPA Angular; [`autoflow-billing`](https://github.com/autoflow-fiap/autoflow-billing) concentra Orçamento e Cobrança; [`autoflow-execucao`](https://github.com/autoflow-fiap/autoflow-execucao) concentra Diagnóstico, Estoque e Execução. `autoflow-ordemservico` fica fora da arquitetura ativa, com histórico preservado. O mapeamento está registrado na [ADR-011](../adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md). [`autoflow-lambda`](https://github.com/autoflow-fiap/autoflow-lambda) mantém autenticação e JWT; [`autoflow-infra`](https://github.com/autoflow-fiap/autoflow-infra) é a plataforma compartilhada de implantação; [`autoflow-db`](https://github.com/autoflow-fiap/autoflow-db) trata infraestrutura de persistência, com a divisão específica de ownership F4 a delimitar na implementação; [`ai-assets`](https://github.com/macalsr/ai-assets) mantém contexto e especificações internas, sem dependência de runtime.

Em 28/12/2026, o PR [#130](https://github.com/autoflow-fiap/autoflow/pull/130) foi integrado à `develop` com checks aprovados, conforme informado pelo time. O código integrado contém uma primeira implementação do coordenador em Atendimento/OS, persistência de checkpoints e Outbox/Inbox. Isso é evidência de código no repositório ativo; não comprova a fatia distribuída, aderência aos contratos F4-02, cobertura de todos os fluxos ou estado implantado. O alinhamento contratual entre os três serviços permanece trabalho técnico de F4-02.

A fundação local preparada usa Java 21, Spring Boot 3.5.14, Maven Wrapper 3.9.15, PostgreSQL 16 em instâncias independentes para Atendimento e Billing, ExtendDB 1.0.0 como emulador compatível com DynamoDB e ElasticMQ 1.7.1 como emulador SQS com quatro destinos lógicos e DLQs, com perfis `local`, `test`, `homolog` e `production`. Verificações iniciais locais de conectividade, inicialização, persistência e mensageria passaram; builds Docker e a verificação Maven seguem em validação complementar. Os serviços ainda não são funcionalmente completos e não há validação AWS nesta atualização. Os emuladores locais não são equivalentes integrais aos serviços gerenciados; DynamoDB e SQS permanecem preferências de implantação condicionadas, e MongoDB/RabbitMQ seguem contingências.

## 4. Decisões consolidadas e referências

| Tema | Decisão e estado | Registro |
|---|---|---|
| Fronteiras | Três serviços da alternativa A aprovados. | [ADR-003](../adr/ADR-003-fronteiras-microsservicos-fase-4.md) |
| Cobrança | Uma obrigação consolidada por OS; adicionais pendentes bloqueiam conclusão e cobrança. | [ADR-004](../adr/ADR-004-cobranca-unica-por-os.md) |
| Saga | Orquestrada e hospedada como módulo de Atendimento/OS. | [ADR-005](../adr/ADR-005-saga-orquestrada.md), [ADR-006](../adr/ADR-006-coordenador-no-atendimento-os.md), [ADR-008](../adr/ADR-008-sagas-e-recuperacao.md) |
| Estado e fechamento | Dez marcos, transições e guardas aprovados; congelamento em transação local de Billing com closureId, obrigação e Outbox atômicos; recuperação para frente. | [ADR-007](../adr/ADR-007-ciclo-global-e-fechamento-comercial.md) |
| Integração e persistência | PostgreSQL em Atendimento/Billing, DynamoDB em Execution e SQS Standard direto são preferências condicionadas; Outbox/Inbox simples e consulta financeira síncrona antes da entrega. | [ADR-009](../adr/ADR-009-persistencia-integracao-pagamento.md) |
| Escopo atual de pagamento | Somente simulador Mercado Pago nesta entrega; sem chamadas externas, credenciais reais ou checkout real. | [RFC-004](RFC-004-pagamentos-simulados-fase-4.md), [ADR-012](../adr/ADR-012-pagamentos-simulados-fase-4.md) |
| Identidade e filiais | Atendimento é autoridade de contas e vínculos; Lambda reaproveitada por contrato autenticado; autorização lógica por filial. | [ADR-010](../adr/ADR-010-identidade-e-isolamento-filial.md) |
| Repositórios ativos | `autoflow` = Atendimento/OS, Saga e Angular; `autoflow-billing` = Orçamento/Cobrança; `autoflow-execucao` = Diagnóstico/Estoque/Execução; `autoflow-ordemservico` fora da arquitetura ativa. | [ADR-011](../adr/ADR-011-mapeamento-repositorios-arquitetura-fase-4.md) |
| Plataforma e qualidade | Reaproveitar Terraform, EKS, API Gateway, New Relic, Angular e Lambda da Fase 3; cobertura mínima de 80% de linhas e ramos por serviço. | [ADR-001](../adr/ADR-001-sequencia-migracao-clean-architecture.md), [ADR-002](../adr/ADR-002-adocao-kubernetes-terraform.md) e regras funcionais oficiais |

O guia funcional oficial contém estados, transições, guardas, causalidade, filiais, pagamento, recuperação e critérios de aceite. Não há uma ADR por estado, endpoint, evento ou decisão rotineira de implementação.

Os [diagramas oficiais da arquitetura-alvo aprovada da Fase 4](../diagramas/fase-4/README.md) representam somente decisões aprovadas e preferências identificadas como condicionadas. A fundação local foi preparada, mas a implementação funcional completa e a validação operacional AWS ainda não ocorreram; os contratos conceituais, eventos, mensagens e operações serão formalizados em F4-02. A arquitetura existente da Fase 3 permanece registrada separadamente em [`architecture.md`](../architecture.md).

## 5. Alternativas e trade-offs

| Alternativa | Resultado |
|---|---|
| Três serviços de negócio com ownership por domínio | Aprovada; mantém Billing junto de orçamento e Execution junto de estoque e trabalhos. |
| Separar Pagamento ou Estoque em serviço adicional | Não selecionada; acrescentaria pipeline, banco, contratos e pontos de falha sem necessidade aprovada. |
| Saga coreografada | Não selecionada; a equipe aprovou coordenação explícita no serviço que mantém o estado global. |
| Saga longa única por OS | Não selecionada; esperas humanas, compromissos de execução e fechamento têm limites diferentes. |
| Fila durável central de operações por OS | Não adotada; a transação local de Billing é o ponto de arbitragem comercial. |
| SNS para todo evento ou Kafka | Não adotados por padrão; SNS depende de fan-out demonstrado, e Kafka de necessidade concreta. |
| Migração histórica/dual write | Não selecionados; dados legados são descartáveis e o cutover é coordenado. |

A transação local não cria atomicidade entre os três serviços. Outbox/Inbox, identidade estável, idempotência e reconciliação limitam duplicação e perda. Efeitos físicos e pagamentos confirmados não são revertidos ficticiamente; falhas após esses efeitos exigem recuperação para frente.

## 6. Preferências técnicas condicionadas

- PostgreSQL para Atendimento/OS e Billing; DynamoDB para Execution.
- SQS Standard direto como preferência inicial; FIFO somente com requisito concreto; SNS somente quando houver fan-out real.
- REST para consultas que exigem resposta imediata e comandos/fatos assíncronos para os handoffs da Saga.
- **Registro histórico, substituído para esta entrega:** Mercado Pago Checkout Pro Orders foi a preferência condicionada anterior. O escopo atual usa exclusivamente o simulador, conforme RFC-004 e ADR-012; não há integração real nesta entrega.
- Reaproveitamento dos roots Terraform, EKS, API Gateway, New Relic, Angular e Lambda da Fase 3, sujeito à compatibilidade dos limites de serviço.

Nenhuma dessas preferências comprova disponibilidade, permissões, custo, capacidade ou comportamento operacional da AWS. Preparação de código e testes locais pode avançar antes da validação; provisionamento e deploy dependentes da AWS aguardam essa etapa.

## 7. Migração, riscos e validação

O desenvolvimento é incremental nos três serviços, com bancos novos, migrations próprias e dados fictícios. Não migrar histórico, credenciais, estoque ou processos ativos do monólito. O cutover é coordenado, com backup preventivo e autorização explícita antes de desativar o legado.

Riscos a cobrir nos testes e na operação: mensagens repetidas/atrasadas, fechamento concorrente com alteração comercial, resultado de pagamento desconhecido, falha após commit, evidência operacional ausente, acesso de filial indevido e perda de resposta depois de um efeito físico. Pagamento e entrega física não formam uma única transação.

O guia funcional oficial define critérios funcionais e testes derivados. Para a entrega, cada serviço precisa de testes unitários, BDD para fluxo principal e falhas distribuídas relevantes, 80% de cobertura de linhas e ramos, checks de qualidade, pipeline independente, contratos/documentação e evidências. A lista acadêmica transcrita está no guia funcional, sujeita à conferência pendente do PDF oficial da Fase 4.

## 8. Aprovação e limites

D-02 está encerrada funcionalmente. A aprovação do congelamento local em Billing não aprova automaticamente formato de payload, nível de isolamento, implementação de Outbox, credenciais, produto Mercado Pago ou operação AWS. Esses detalhes são fechados durante o trabalho técnico sem alterar as invariantes aprovadas.

**Atualização de escopo em 01/01/2027:** a preferência condicionada de integração Mercado Pago registrada nesta RFC é histórica e foi substituída para esta entrega pela [RFC-004](RFC-004-pagamentos-simulados-fase-4.md) e [ADR-012](../adr/ADR-012-pagamentos-simulados-fase-4.md). O requisito oficial permanece inalterado; esta atualização não afirma dispensa da FIAP.

A aprovação documental não comprova implementação, execução de testes, recursos implantados ou ingestão New Relic.

## Referências

- [Regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).
- [ADR-003 — fronteiras dos microsserviços](../adr/ADR-003-fronteiras-microsservicos-fase-4.md).
- [ADR-004 — cobrança única por OS](../adr/ADR-004-cobranca-unica-por-os.md).
- [ADR-005 — Saga orquestrada](../adr/ADR-005-saga-orquestrada.md).
- [ADR-006 — coordenador em Atendimento/OS](../adr/ADR-006-coordenador-no-atendimento-os.md).
- [ADR-007 — ciclo global e fechamento comercial](../adr/ADR-007-ciclo-global-e-fechamento-comercial.md).
- [ADR-008 — Sagas e recuperação](../adr/ADR-008-sagas-e-recuperacao.md).
- [ADR-009 — persistência, integração e pagamento](../adr/ADR-009-persistencia-integracao-pagamento.md).
- [RFC-004 — escopo de pagamentos simulados](RFC-004-pagamentos-simulados-fase-4.md) e [ADR-012](../adr/ADR-012-pagamentos-simulados-fase-4.md).
- [ADR-010 — identidade e isolamento por filial](../adr/ADR-010-identidade-e-isolamento-filial.md).
- [Arquitetura declarada da Fase 3](../architecture.md).
