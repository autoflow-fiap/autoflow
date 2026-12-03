# ADR-007 — Ciclo global da OS e fechamento comercial em Billing

- **Status:** Aceita pelo time; implementação pendente.
- **Data:** 02/12/2026.
- **Escopo:** autoridade e marcos globais da OS, transação local de congelamento comercial e recuperação do fechamento.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- **Regras funcionais:** [AutoFlow — regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).
- **Complementa:** [ADR-003 — fronteiras dos microsserviços](ADR-003-fronteiras-microsservicos-fase-4.md) e [ADR-004 — cobrança única por OS](ADR-004-cobranca-unica-por-os.md).

## Contexto

As decisões U-16 a U-26 definiram Atendimento/OS como autoridade dos marcos globais, dez estados resumidos, duas formas distintas de encerramento e a política de concorrência comercial. A aprovação posterior de D-02 escolheu a transação local no serviço proprietário de Billing para arbitrar o congelamento. O histórico da Fase 3 não precisa ser migrado.

É necessário preservar as regras funcionais sem transformá-las em uma fila central ou em uma transação distribuída. Os contratos e mecanismos físicos devem respeitar o mesmo invariante.

## Decisão

1. Atendimento/OS é autoridade dos dez marcos globais descritos na especificação funcional. Cada serviço mantém autoridade sobre seus fatos locais e o coordenador mantém checkpoints da Saga separados do estado de negócio.
2. O fechamento usa uma transação local no banco de Billing. A transação compara o conjunto e as revisões comerciais atuais com o conjunto esperado, valida evidências operacionais recebidas, confirma ausência de adicionais pendentes, congela o escopo e cria uma obrigação consolidada única por OS.
3. closureId é identidade estável da operação de fechamento. Billing persiste closureId, congelamento, obrigação e registro de Outbox atomicamente. Repetir a operação com o mesmo closureId retorna o mesmo resultado e não cria obrigação adicional.
4. Toda mutação comercial ordinária de escopo ou valor verifica o congelamento dentro da transação de Billing. Se a alteração prevalecer antes, o fechamento retorna conflito para nova avaliação. Se o congelamento prevalecer, a alteração é rejeitada. Pagamento e reconciliação da obrigação já congelada continuam permitidos.
5. Atendimento retoma o fechamento pelo checkpoint e pelo mesmo closureId. Depois do congelamento confirmado, falha técnica é recuperada para frente; não descongela nem reabre automaticamente a OS.
6. Não existe fila durável central de operações por OS. O serviço que possui os dados comerciais é o ponto único de arbitragem.
7. Entrega reparada exige confirmação financeira autoritativa de Billing e transferência física por atendente autorizado para a filial. A retirada após recusa do orçamento principal é registrada separadamente e não exige pagamento.

## Justificativa e alternativas

A transação local usa a autoridade comercial já existente e serializa a corrida entre fechamento e mutações sem duplicar ownership nem exigir atomicidade entre bancos. closureId oferece identidade estável para resposta perdida e retry; Outbox na mesma transação evita publicar um fechamento que não ficou persistido.

| Alternativa | Resultado | Consequência |
|---|---|---|
| Congelamento transacional no banco de Billing, com Outbox e retry pelo mesmo closureId | Aceita | Menor ponto de serialização que protege todas as gravações comerciais; Atendimento mantém checkpoint separado. |
| Fila durável central de operações por OS | Não adotada | Acrescentaria journal, lifecycle, receipts e disciplina de roteamento sem retirar a validação necessária nos serviços proprietários. |
| Versão global da OS como único mecanismo de concorrência | Não adotada | Não serializa atomicamente gravações comerciais que pertencem a Billing. |

## Consequências e limites

- Nenhuma escrita comercial ordinária pode ignorar o marcador de congelamento.
- A transação não consulta o banco de Execution; usa evidências autenticadas e imutáveis que identificam OS, filial, compromisso, revisão e trabalho concluído.
- A Outbox é gravada no mesmo commit local do fechamento; a publicação e o consumo são assíncronos e idempotentes.
- Pagamento, transferência física e estado global não formam uma transação distribuída. A transferência física já realizada é reconciliada manualmente e para frente.
- Permanecem escolhas de implementação: formato do closureId, esquema e constraints, nível de isolamento/serialização local, endpoint e payloads, transporte e operação da Outbox. Elas não reabrem a aprovação do invariante.
- Cancelamento excepcional, reabertura comercial e correção material após congelamento ficam fora do fluxo ordinário e requerem intervenção manual auditável.

## Rastreabilidade

Este registro consolida U-16 a U-26, D-02 e a aprovação posterior do congelamento local em Billing. A matriz oficial de estados, transições, guardas, regras financeiras e testes derivados está em [requisitos-funcionais-fase-4.md](../requisitos-funcionais-fase-4.md).

## Referências

- [RFC-003 — análise e decisões da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [Regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).
- [ADR-004 — cobrança consolidada por OS](ADR-004-cobranca-unica-por-os.md).
- [Fluxos funcionais e máquina de estados global da OS](../diagramas/fase-4/02-fluxos-funcionais.md) e [Sagas de fechamento e concorrência comercial](../diagramas/fase-4/03-sagas-e-consistencia.md).
