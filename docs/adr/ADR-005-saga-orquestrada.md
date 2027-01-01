# ADR-005 — Saga orquestrada para a Fase 4

- **Status:** Aceita pelo time; implementação pendente.
- **Data:** 22/11/2026.
- **Escopo:** estilo de coordenação das transações distribuídas da Fase 4.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).

## Contexto

A Fase 4 exige Saga para coordenar transações que atravessam serviços e permitir recuperação/compensação diante de falhas. O backend atual mantém os fluxos em transações locais; a inspeção não encontrou implementação de Saga distribuída.

O time já aprovou três serviços de negócio: Atendimento/OS, Orçamento/Cobrança e Diagnóstico/Execução. Também definiu pagamento após concluir o reparo e antes da entrega, cobrança consolidada por OS e regras para adicionais. Essas decisões não determinam que todo o ciclo da OS componha uma única Saga de longa duração.

A análise comparou coordenação explícita, que mantém o avanço do processo num orquestrador, com coreografia, em que os participantes reagem a eventos. A AWS descreve a orquestração como coordenação central e identifica idempotência, consistência eventual, observabilidade e risco de ponto único de falha como questões a tratar ([Saga orchestration pattern](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/saga-orchestration.html)). Essa referência embasa os trade-offs do padrão; não seleciona uma plataforma para o AutoFlow.

## Decisão

O time decidiu adotar **Saga orquestrada** para os fluxos distribuídos da Fase 4.

O coordenador acompanha etapas e resultados do processo, enquanto cada serviço de negócio mantém autoridade sobre seus próprios dados e regras. A decisão não atribui ao coordenador acesso direto aos bancos dos participantes nem transfere a autoridade de Atendimento/OS, Orçamento/Cobrança ou Diagnóstico/Execução.

## Justificativa e alternativas consideradas

O time escolheu a alternativa de orquestração apresentada nesta ADR. Ela torna explícitos o avanço do processo e o acompanhamento de suas respostas em um coordenador. A coreografia também era viável, mas não foi selecionada.

Esta justificativa registra as propriedades comparadas e a escolha expressa, sem atribuir ao time uma prioridade ou motivação adicional que não tenha sido registrada.

| Alternativa | Resultado | Consequência avaliada |
|---|---|---|
| Saga orquestrada | Aceita | Mantém a coordenação do avanço do processo explícita; exige persistência, retomada, correlação, tratamento de repetições e operação do coordenador |
| Saga coreografada | Não selecionada | Evita um coordenador central; exige acompanhar sequência, esperas e recuperação entre participantes e consumidores de eventos |

## Consequências e limites

- O estado de coordenação precisa ser persistido e retomado após falhas. Esse estado é separado do estado de negócio da OS e não torna o coordenador dono dos dados dos serviços.
- Repetições, respostas atrasadas e concorrência exigem correlação e processamento idempotente nos pontos aplicáveis. A orquestração não resolve essas propriedades por si só.
- O coordenador pode se tornar um ponto de falha operacional; disponibilidade, recuperação e observabilidade precisam ser desenhadas e verificadas. Hospedar o coordenador num serviço separado, por si só, não garante disponibilidade.
- A decisão de estilo, por si só, **não define** onde hospedar o coordenador; essa localização foi escolhida depois na ADR-006. Também não escolhe framework, broker, banco, limites de cada Saga, compensações, timeouts ou política de retry. A decisão atual de pagamento simulado está em [ADR-012](ADR-012-pagamentos-simulados-fase-4.md).
- Compensações não podem presumir reversão de efeitos físicos, como reparo concluído, nem de efeitos financeiros já confirmados. Recuperação e intervenção para esses casos permanecem a detalhar.
- A escolha documenta uma decisão arquitetural; nenhum código foi implementado e nenhum ambiente foi implantado ou validado por esta ADR.

## Referências

- [RFC-003 — análise e decisões da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [AWS Prescriptive Guidance — Saga orchestration pattern](https://docs.aws.amazon.com/prescriptive-guidance/latest/cloud-design-patterns/saga-orchestration.html).
- [ADR-006 — hospedagem do coordenador em Atendimento/OS](ADR-006-coordenador-no-atendimento-os.md), que complementa esta decisão de estilo.
- [Diagramas de Sagas e consistência distribuída](../diagramas/fase-4/03-sagas-e-consistencia.md).
