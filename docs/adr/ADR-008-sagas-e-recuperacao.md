# ADR-008 — Sagas delimitadas e recuperação de falhas

- **Status:** Aceita pelo time; implementação pendente.
- **Data:** 02/12/2026.
- **Escopo:** limites das Sagas, checkpoints, execução por compromisso, compensação e recuperação.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- **Regras funcionais:** [AutoFlow — regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).
- **Complementa:** [ADR-005 — Saga orquestrada](ADR-005-saga-orquestrada.md) e [ADR-006 — coordenador em Atendimento/OS](ADR-006-coordenador-no-atendimento-os.md).

## Contexto

As ADRs-005 e 006 escolheram Saga orquestrada e o módulo coordenador no deploy de Atendimento/OS. As decisões U-12 a U-15 e D-13 definiram limites e recuperação, antes registrados em rascunhos intermediários. O ciclo completo da OS não deve ser uma única Saga longa, e não há compensação segura para todo efeito físico ou financeiro.

## Decisão

- Atendimento/OS persiste checkpoints duráveis separados do estado global da OS.
- A coordenação é dividida em espera por decisão humana, uma Saga de execução por orçamento aprovado e uma Saga de fechamento por OS. Os trabalhos contidos no mesmo orçamento aprovado seguem juntos.
- Cada participante mantém autoridade sobre os próprios dados; mensagens e comandos têm identidade estável, correlação e tratamento idempotente.
- Antes do início físico, Execution reserva estoque atomicamente por unidade de trabalho e filial. A reserva só pode ser liberada quando o aborto for definitivo e houver prova de que não foi consumida. Timeout ou resposta perdida não prova isso.
- Compensar somente efeitos reversíveis quando a compensação for segura. Após reparo, consumo, pagamento ou entrega física, preservar o fato e recuperar para frente. Não fazer reembolso automático por falha técnica.
- Resultado de pagamento pendente/desconhecido é reconciliado antes de outra tentativa.
- Redrive e intervenção manual devem deixar trilha auditável. Painel genérico de Saga, engine universal de replay e compensações fictícias estão fora do escopo inicial.

## Justificativa e alternativas

Limites por compromisso reduzem o tempo de vida dos checkpoints e mantêm explícitos os pontos de decisão humana, execução física e fechamento. Recuperar para frente após efeitos irreversíveis mantém o histórico factual e evita que uma compensação invente um estado que nunca ocorreu.

| Alternativa | Resultado | Consequência |
|---|---|---|
| Sagas delimitadas, checkpoint durável em Atendimento e recuperação por serviço | Aceita | Mantém coordenação explícita sem retirar ownership; requer contratos idempotentes e reconciliação. |
| Uma Saga longa por OS | Não adotada | Acoplaria esperas humanas, trabalhos múltiplos e fechamento em um único ciclo de vida. |
| Compensar automaticamente qualquer falha | Não adotada | Não é possível reverter de modo fictício reparo, pagamento, consumo ou transferência física. |
| Engine genérico de recuperação e painel completo na primeira entrega | Fora do escopo | Criaria abstração e operação adicionais sem necessidade demonstrada para o fluxo inicial. |

## Consequências e limites

- Os contratos definem os checkpoints e a identidade; não se cria fila central durável por OS.
- A política de transporte continua condicionada às decisões da ADR-009.
- Timeouts, limites de retry, endpoints, schemas e ordem técnica de cada participante são fechados ao implementar os contratos.
- Intervenções por cancelamento excepcional, estorno e contestação podem permanecer manuais se houver um tratamento seguro e auditável.

## Rastreabilidade

Este registro consolida U-10 a U-15, D-03 e D-13. As regras funcionais e os cenários de teste derivados estão em [requisitos-funcionais-fase-4.md](../requisitos-funcionais-fase-4.md).

## Referências

- [ADR-012 — pagamentos simulados na Fase 4](ADR-012-pagamentos-simulados-fase-4.md).

- [RFC-003 — análise e decisões da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [Regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).
- [ADR-005 — Saga orquestrada](ADR-005-saga-orquestrada.md).
- [ADR-006 — coordenador em Atendimento/OS](ADR-006-coordenador-no-atendimento-os.md).
- [Diagramas de execução, compensação e recuperação](../diagramas/fase-4/03-sagas-e-consistencia.md).
