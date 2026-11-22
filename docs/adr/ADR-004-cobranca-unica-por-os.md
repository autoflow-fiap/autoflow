# ADR-004 — Cobrança única por ordem de serviço

- **Status:** Aceita pelo time; implementação pendente.
- **Data:** 22/11/2026.
- **Escopo:** cobrança consolidada por OS, fechamento diante de adicionais pendentes e ausência de cobrança de diagnóstico quando o orçamento principal é recusado.
- **RFC relacionada:** [RFC-003 — microsserviços da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).

## Contexto

O time definiu pagamento após concluir o reparo e antes da entrega. A [ADR-003](ADR-003-fronteiras-microsservicos-fase-4.md) atribui orçamentos, versões, valores aceitos e pagamentos ao serviço Orçamento/Cobrança.

O modelo atual distingue orçamento principal e complementares, preservando seus itens e valores em snapshots (`OrcamentoFactory.java`). Isso permite comparar uma cobrança do total aprovado com cobranças independentes por orçamento. O código inspecionado ainda não implementa a integração de pagamento.

## Decisão

O time decidiu adotar **uma cobrança consolidada por OS**, composta pelo orçamento principal e pelos adicionais aprovados que integram o valor devido, após a conclusão do reparo e antes da entrega.

Orçamento/Cobrança mantém a composição e a referência às versões aprovadas. O total considera valores autorizados, conforme a ADR-003, e não deve duplicar adicionais ou incluir versões substituídas. Exemplo ilustrativo: principal de R$ 1.000 e adicional aprovado de R$ 300 resultam numa cobrança de R$ 1.300.

Cobranças independentes para o principal e para cada adicional não foram selecionadas. Essa escolha não define o produto/API Mercado Pago, parcelamento, meios de pagamento ou tratamento de ajustes após o fechamento.

### Complemento aprovado pelo time — adicionais pendentes

Após a decisão de cobrança única, o time aprovou a seguinte regra de fechamento:

- Os reparos já aprovados podem continuar enquanto o cliente decide sobre um adicional.
- A conclusão da OS e a geração da cobrança ficam bloqueadas enquanto houver adicional aguardando aprovação ou recusa.
- Adicional aprovado passa a integrar o trabalho autorizado e precisa ser executado antes da conclusão e da cobrança.
- Adicional recusado não é executado nem incluído na cobrança; permanecem os valores dos trabalhos aprovados.

Resolver a pendência de aprovação não significa que o reparo foi concluído. O fechamento também depende da conclusão dos trabalhos aprovados, conforme a regra de pagamento após reparo. Nenhuma ausência de resposta equivale automaticamente a recusa.

### Complemento aprovado pelo time — diagnóstico gratuito na recusa

O time decidiu manter o diagnóstico gratuito quando o cliente recusa o orçamento principal antes da execução dos reparos. Esse caminho encerra a OS sem executar o reparo recusado e sem gerar cobrança de diagnóstico ou do orçamento recusado, preservando o registro da recusa.

A entrega nesse cenário não depende de confirmar um pagamento inexistente. A regra de pagamento antes da entrega continua válida para a OS com reparos aprovados e realizados. O desenho dos estados e contratos precisa distinguir encerramento sem obrigação financeira de reparo concluído aguardando pagamento.

Essa decisão não torna gratuitos serviços de catálogo previamente contratados nem define cancelamento depois de executar um reparo; esses casos não foram discutidos nesta aprovação.

### Complemento aprovado pelo time — nova tentativa por cliente ou atendente

Após recusa confirmada de um pagamento, tanto o cliente quanto o atendente podem iniciar uma nova tentativa vinculada à mesma cobrança da OS. O time aprovou ambos os caminhos, preservando o valor autorizado e a condição de pagamento antes da entrega.

A aprovação define quem pode solicitar a tentativa. Autorização de acesso à OS/cobrança, auditoria do solicitante, experiência de pagamento, prevenção de solicitações concorrentes e integração com o provedor ainda precisam ser detalhadas. Não foi aprovado retry automático nem repetição de pagamento pendente, desconhecido ou já confirmado.

## Justificativa e alternativas consideradas

A aprovação decorre da escolha expressa do time entre as duas alternativas apresentadas. A comparação identificou os seguintes efeitos:

| Alternativa | Resultado | Consequência avaliada |
|---|---|---|
| Uma cobrança por OS | Aceita | Um total consolidado para verificar na entrega, preservando a rastreabilidade dos orçamentos integrantes |
| Uma cobrança por orçamento principal/complementar | Não selecionada | Exigiria acompanhar resultados independentes e tratar situações em que apenas algumas cobranças estivessem pagas |

Não foram realizados testes de integração ou comparações de desempenho/custo.

## Consequências

- O desenho de dados e contratos deve distinguir o total devido da OS dos orçamentos que o compõem.
- O fechamento precisa identificar as versões aprovadas e comprovar que não existem adicionais aguardando decisão nem trabalhos aprovados ainda por concluir. O mecanismo distribuído dessa verificação permanece pendente.
- Confirmação de pagamento e condição de entrega referem-se à cobrança consolidada; a comunicação entre serviços permanece pendente.
- Alteração do total após fechamento exige regra comercial explícita e não pode ser tratada silenciosamente como mera repetição técnica.

## Limites e pendências

“Cobrança única” define a obrigação financeira, não a quantidade de tentativas de pagamento. Cliente e atendente podem solicitar nova tentativa após recusa confirmada. Limites, concorrência, reconciliação de resultado desconhecido e prevenção de pagamento duplicado ainda serão definidos; nenhuma garantia de API ou estratégia de retry automático foi aprovada.

Permanecem pendentes: prazos, lembretes e tratamento operacional de ausência de resposta; efeitos de cancelamento de serviço; descontos, revisões, estornos e exceções de entrega para OS com obrigação financeira. Não foi aprovado cancelamento automático, expiração, reabertura ou transferência de adicionais para nova OS. O bloqueio por adicional pendente e a gratuidade do diagnóstico na recusa do principal estão aprovados.

Esta ADR complementa a ADR-003 sem alterar as fronteiras dos serviços. Os estados distribuídos, a reconciliação e os demais pontos de D-02 e D-08 continuam abertos. Nenhum código ou recurso externo foi alterado como parte desta decisão.

## Referências

- [RFC-003 — análise e decisões da Fase 4](../rfc/RFC-003-microsservicos-fase-4.md).
- [ADR-003 — fronteiras dos serviços](ADR-003-fronteiras-microsservicos-fase-4.md).
