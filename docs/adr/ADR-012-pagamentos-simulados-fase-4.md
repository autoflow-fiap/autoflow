# ADR-012 — Pagamentos simulados nesta entrega da Fase 4

- **Status:** aprovada para o escopo interno desta entrega.
- **Data:** 01/01/2027.
- **RFC relacionada:** [RFC-004 — escopo de pagamentos simulados](../rfc/RFC-004-pagamentos-simulados-fase-4.md).
- **Decisões históricas relacionadas:** [RFC-003](../rfc/RFC-003-microsservicos-fase-4.md) e [ADR-009](ADR-009-persistencia-integracao-pagamento.md).

## Contexto

A preferência condicionada anterior por Checkout Pro Orders criava uma expectativa de integração real. A equipe definiu que esta entrega usará exclusivamente um simulador. O enunciado oficial permanece inalterado e continua incluindo integração com Mercado Pago; esta ADR não declara dispensa da FIAP.

## Decisão

Manter `MercadoPagoGateway` e `SimulatedMercadoPagoGateway`, incluindo compatibilidade com o formato de resposta da API do Mercado Pago e configurações locais necessárias aos cenários simulados. Não implementar chamadas externas, credenciais reais, webhooks externos ou checkout real.

O Billing continua dono da obrigação única por OS e das tentativas idempotentes. O simulador representa aprovação, recusa, pendência e resultado desconhecido. Pendência e desconhecido exigem reconciliação da mesma tentativa; a guarda de entrega reparada continua exigindo pagamento aprovado/confirmado. A Saga e os contratos entre serviços permanecem vigentes.

## Consequências

- RFC-003/ADR-009 preservam a decisão anterior como histórico; esta ADR passa a definir o escopo atual de pagamento.
- Contratos de serviço descrevem o comportamento e os estados de Billing, não uma integração externa.
- O plano da equipe diverge do requisito oficial de integração e deve reportar essa divergência sem reescrever o enunciado.
- Não há alteração de arquitetura dos três serviços, ownership, fechamento, compensação ou recuperação.
