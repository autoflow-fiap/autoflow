# ADR-009 — Preferências condicionadas de persistência, integração e pagamento

- **Status:** Diretrizes aprovadas; seleção de produtos e validação operacional pendentes.
- **Data:** 02/12/2026.
- **Escopo:** ownership de dados, comunicação entre serviços e integração de pagamento.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- **Regras funcionais:** [AutoFlow — regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).

> **Atualização de escopo em 01/01/2027:** a preferência condicionada por Checkout Pro Orders abaixo é mantida como histórico da decisão original. Para esta entrega ela foi substituída pela decisão de usar somente o simulador, sem chamadas externas, credenciais reais ou checkout real. Consulte [RFC-004](../rfc/RFC-004-pagamentos-simulados-fase-4.md) e [ADR-012](ADR-012-pagamentos-simulados-fase-4.md). O enunciado oficial não foi alterado e não se declara dispensa da FIAP.

## Contexto

A separação em três serviços exige bancos próprios e comunicação sem acesso a banco alheio. D-04 a D-06 e D-08 encerraram investigações e aprovaram princípios e preferências condicionadas. As tecnologias e recursos AWS ainda dependem de validação operacional posterior.

## Decisão

- Preferir PostgreSQL para Atendimento/OS e Billing e DynamoDB para Execution, em bancos próprios por serviço. São preferências condicionadas, ainda não validação de adequação ou disponibilidade.
- Preferir SQS Standard direto como mensageria inicial. SNS só será introduzido se houver requisito demonstrado de fan-out; FIFO depende de necessidade concreta de ordenação.
- Usar REST para consulta que exige resposta imediata, incluindo consulta financeira autoritativa a Billing antes da entrega reparada; comandos da Saga e fatos confirmados usam comunicação assíncrona.
- Aplicar Outbox/Inbox simples, transações locais, identidade estável em retry/redrive, idempotência persistente, ack após commit e versionamento compatível. Nenhum serviço consulta diretamente banco de outro serviço.
- Avaliar Checkout Pro Orders como preferência para Mercado Pago. A seleção final depende de confirmar que retry, resposta desconhecida e reconciliação mantêm uma obrigação por OS sem cobrança duplicada.
- Não assumir integração, permissões, recursos ou operação AWS válidos antes da validação posterior.

## Justificativa e alternativas

As preferências reduzem a quantidade de mecanismos e preservam o ownership local: duas bases relacionais para os serviços transacionais e uma não relacional para execução; SQS Standard sem camada de fan-out não requerida; REST para a consulta financeira que bloqueia a entrega. Isso permanece recomendação condicionada, não resultado de prova operacional.

| Alternativa | Estado |
|---|---|
| PostgreSQL para Atendimento/Billing e DynamoDB para Execution | Preferência condicionada. |
| SQS Standard direto | Preferência condicionada; SNS sem fan-out comprovado não é adotado. |
| MongoDB, RabbitMQ, SQS FIFO, Kafka ou SNS em toda mensagem | Não selecionados para o desenho inicial; podem voltar à análise somente com necessidade concreta. |
| Checkout Pro Orders | Preferência condicionada, sujeita a compatibilidade com reconciliação e idempotência. |
| Transação distribuída ou acesso direto a outro banco | Não adotados. |

## Consequências e limites

- Esquemas, migrations, payloads, APIs, seleção definitiva do Mercado Pago, mecanismo de Outbox no DynamoDB, DLQ/redrive e provisionamento dependem de detalhamento ou validação específica.
- A consulta REST financeira não cria atomicidade entre pagamento e entrega física.
- Preparação e testes locais não dependem da validação AWS; provisionamento e deploy que dependam de AWS ficam bloqueados até essa validação.
- Não houve validação AWS nem confirmação operacional de serviço, permissão, capacidade ou custo.

## Rastreabilidade

Consolida as diretrizes D-04, D-05, D-06 e D-08. Os limites funcionais de retry, pagamento e entrega estão em [requisitos-funcionais-fase-4.md](../requisitos-funcionais-fase-4.md).

## Referências

- [RFC-003 — análise e decisões da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [Regras funcionais da Fase 4](../requisitos-funcionais-fase-4.md).
- [ADR-007 — ciclo global e fechamento comercial](ADR-007-ciclo-global-e-fechamento-comercial.md).
- [Arquitetura-alvo e preferências condicionadas](../diagramas/fase-4/01-arquitetura.md) e [fluxos de consistência distribuída](../diagramas/fase-4/03-sagas-e-consistencia.md).
