# RFC-004 — Escopo de pagamentos simulados na Fase 4

- **Estado:** aprovada para o planejamento interno desta entrega.
- **Data:** 01/01/2027.
- **Decisão registrada por:** equipe do AutoFlow.
- **Substitui:** somente a preferência condicionada por integração real descrita na RFC-003/ADR-009 para esta entrega; o histórico original permanece preservado.
- **Regras funcionais:** [guia da Fase 4](../requisitos-funcionais-fase-4.md).

## Contexto

O enunciado oficial da Fase 4 inclui integração com Mercado Pago. O plano interno anterior mantinha Checkout Pro Orders como preferência condicionada. A equipe alterou o escopo desta entrega para usar exclusivamente pagamentos simulados. Esta alteração é uma decisão interna de planejamento: não altera o enunciado oficial e não afirma que a FIAP dispensou a integração.

## Decisão

Billing mantém `MercadoPagoGateway`, `SimulatedMercadoPagoGateway` e a compatibilidade de formato com respostas da API do Mercado Pago. O gateway permanece simulado em todos os perfis desta entrega: sem chamadas externas, credenciais reais, webhook externo ou checkout real. As configurações locais usadas para conduzir os cenários simulados permanecem disponíveis.

Billing mantém uma única obrigação financeira por OS, tentativas idempotentes vinculadas a `paymentAttemptId` estável e os resultados simulados de aprovação, recusa, pendência e resultado desconhecido. Pendência e resultado desconhecido exigem reconciliação pela mesma identidade antes de nova tentativa; só aprovação confirmada libera a guarda financeira de entrega. A mudança não altera contratos entre serviços, fechamento, guardas de entrega, Saga, compensação ou recuperação para frente.

## Consequências e evidências

- O escopo interno e os critérios de implementação devem dizer claramente que somente o simulador é usado nesta entrega.
- A forma do payload do simulador pode continuar compatível com Mercado Pago, mas isso não representa conexão com o provedor.
- O requisito oficial de integração continua sendo uma divergência explícita a reportar na avaliação e na entrega acadêmica.
- O comportamento deve ser validado por testes locais de aprovação, recusa, pendência, resultado desconhecido, idempotência e reconciliação.

## Histórico

A RFC-003 e a ADR-009 registram a preferência condicionada anterior por Checkout Pro Orders. Essa decisão histórica não foi apagada; para o escopo desta entrega, foi substituída por esta RFC e pela [ADR-012](../adr/ADR-012-pagamentos-simulados-fase-4.md).
