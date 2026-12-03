# ADR-006 — Coordenador da Saga hospedado em Atendimento/OS

- **Status:** Aceita pelo time; implementação pendente.
- **Data:** 22/11/2026.
- **Escopo:** hospedagem e ciclo de deploy do coordenador de Saga aprovado na ADR-005.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- **ADR complementar:** [ADR-005 — Saga orquestrada](ADR-005-saga-orquestrada.md).

## Contexto

O time aprovou Saga orquestrada na ADR-005. A comparação de hospedagem considerou um módulo interno de Atendimento/OS, compartilhando o deploy desse serviço, e um serviço técnico independente com deploy próprio. Atendimento/OS é responsável pelo estado global e pelas transições da OS, enquanto Orçamento/Cobrança e Diagnóstico/Execução mantêm autoridade sobre seus dados e regras.

O coordenador precisa manter seu estado de processo persistido e recuperável, separado do estado de negócio da OS. Hospedá-lo junto de Atendimento/OS não lhe dá acesso direto às bases dos demais serviços nem transfere a autoridade dos participantes.

## Decisão

O time decidiu hospedar o coordenador como **módulo interno de Atendimento/OS**, compartilhando o deploy desse serviço.

Se houver necessidade futura de evolução e operação independentes, a localização poderá ser reavaliada. Essa possibilidade não constitui uma decisão de extração ou um compromisso de criar um novo serviço técnico agora.

## Justificativa e alternativas consideradas

O time escolheu compartilhar o deploy de Atendimento/OS. Essa alternativa reduz componentes separados nesta fase. O custo é acoplar releases, capacidade e falhas de deploy do coordenador às de Atendimento/OS.

| Alternativa | Resultado | Consequência avaliada |
|---|---|---|
| Módulo interno de Atendimento/OS, deploy compartilhado | Aceita | Menos componentes operacionais; releases, capacidade e falhas de deploy são compartilhados |
| Serviço técnico independente, deploy próprio | Não selecionada nesta etapa | Permite evolução e dimensionamento independentes; acrescenta contratos, infraestrutura, observabilidade e integração. Um deploy separado, por si só, não garante disponibilidade |

## Consequências e limites

- Atendimento/OS hospeda o módulo de coordenação, mas não passa a ser proprietário dos dados ou das regras de Orçamento/Cobrança e Diagnóstico/Execução.
- O estado de coordenação permanece separado do estado de negócio da OS. Persistência, retomada, correlação e processamento idempotente continuam necessários.
- O deploy compartilhado vincula a disponibilidade operacional do módulo ao serviço anfitrião. O desenho precisa considerar falhas, reinícios e evolução do deploy de Atendimento/OS.
- A decisão não escolhe framework, broker ou banco, nem define quantidade/limites das Sagas, compensações, timeouts, política de retry ou contratos.
- A eventual evolução para deploy independente depende de necessidade concreta e de uma decisão posterior; não foi definido como nem quando ocorreria.
- A escolha documenta a hospedagem; nenhum código foi implementado e nenhum ambiente foi implantado ou validado por esta ADR.

## Referências

- [RFC-003 — análise e decisões da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [ADR-005 — Saga orquestrada](ADR-005-saga-orquestrada.md).
- [ADR-003 — fronteiras dos microsserviços](ADR-003-fronteiras-microsservicos-fase-4.md).
- [Diagramas de Sagas e consistência distribuída](../diagramas/fase-4/03-sagas-e-consistencia.md).
