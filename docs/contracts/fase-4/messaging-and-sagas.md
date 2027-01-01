# Mensageria, semântica e Sagas

## 1. Tipo de mensagem e resultado

- **Comando** pede que o serviço proprietário execute uma ação (`messageKind: command`). Não afirma que ela ocorreu. O consumidor confirma o resultado por evento após persistir o fato.
- **Evento** (`messageKind: event`) afirma um fato que já foi confirmado e persistido pelo serviço produtor. Nunca publicar `started`, `completed`, `released`, `confirmed` ou `available` antes do commit local correspondente.
- **Falha definitiva de negócio** é um evento explícito de rejeição/conflito, sem o efeito pedido. É consumível e não deve ser repetido como se transitória fosse.
- **Falha transitória** não vira evento terminal: a mensagem não é confirmada, usa retry com backoff e, após o limite operacional, vai para DLQ. A causa é corrigida antes do redrive.
- **Resultado desconhecido** não é sucesso nem falha. O produtor/consumidor usa o mesmo ID para consultar o serviço autoridade. Não criar nova reserva, tentativa de pagamento ou fechamento; não liberar reserva por timeout; não avançar o marco global.
- `billing.closure.result.v1` informa `CONFIRMED`, `CONFLICTED` ou `DEFERRED`. `DEFERRED` significa que a projeção local de evidência ainda não contém fato necessário; é transitório e reutiliza o mesmo `closureId`. `CONFLICTED` é definitivo para aquele snapshot; Atendimento reavalia e cria novo `closureId` se o corpo comercial mudar.

## 2. Envelope versionado

Cada comando/evento está em [`schemas/messages.schema.json`](schemas/messages.schema.json), com um exemplo por tipo em [`examples/messages.json`](examples/messages.json).

| Campo | Semântica |
|---|---|
| `messageId` | Identidade estável da mensagem; dedup no Inbox. Um redrive mantém o mesmo valor. |
| `messageKind`, `messageType`, `schemaVersion` | Comando/evento, nome discriminado e versão do contrato/schema. Mudança incompatível cria nova versão de contrato. |
| `producer` | Owner que originou a mensagem (`atendimento`, `billing`, `execution`). |
| `osId`, `branchId` | Contexto de negócio. `branchId` continua dado não confiável até validação do owner. |
| `correlationId`, `causationId`, `sagaId` | Correlação ponta a ponta, mensagem/fato que causou esta mensagem e identidade do processo Saga delimitado. |
| `commitmentId`, `commitmentRevision`, `closureId`, `idempotencyKey` | Presentes quando aplicável; são identidade de negócio/execução, não versão do schema. |
| `aggregateType`, `aggregateId`, `aggregateVersion` | Agregado do produtor e versão confirmada do agregado no commit. Não é número de mensagem. |
| `publicationSequence` | Sequência monotônica da Outbox dentro de `(producer, aggregateType, aggregateId)`. Consumidores não assumem contiguidade nem entrega ordenada. |
| `occurredAt` | Instante UTC para auditoria e observabilidade. Nunca é critério de ordenação ou de recência suficiente. |
| `payload` | Fato ou solicitação de negócio descrita no schema específico. Não contém modelo ORM/documento persistido. |

Versão de agregado, sequência publicada e `schemaVersion` são dimensões independentes. Uma lacuna de sequência/versão não prova perda; avaliar `messageId`, causalidade, revisões e estágio, e reconciliar com o owner quando necessário.

## 3. Topologia lógica mínima

Preferência inicial: filas SQS Standard diretas, condicionadas a validação operacional posterior. Os nomes abaixo são destinos lógicos, não recursos provisionados nem compromisso de nome físico:

| Destino lógico | Produtor(es) | Consumidor | Conteúdo |
|---|---|---|---|
| `execution.commands` | Atendimento | Execution | Iniciar diagnóstico; preparar compromisso; liberar reserva. |
| `billing.commands` | Atendimento | Billing | Publicar orçamento; fechar escopo com `closureId`. |
| `atendimento.events` | Execution e Billing | Atendimento | Diagnóstico, disponibilidade/decisão de orçamento, reserva, início/consumo/conclusão, fechamento e resultados financeiros. |
| `billing.execution-facts` | Execution | Billing | Fatos de início físico e conclusão/evidências por compromisso e revisão usados nas guardas e no fechamento local. |

`execution.commitment.completed` e `execution.work.started` têm dois consumidores demonstrados; o produtor Outbox roteia a mesma identidade lógica para uma fila de cada consumidor. Isso é fan-out delimitado por contrato, não exige SNS. Cada consumer tem Inbox independente. SQS Standard pode duplicar e reordenar; FIFO não é necessário para a semântica descrita.

Não existe fila central por OS. Os checkpoints duráveis estão no armazenamento de Atendimento; os compromissos, fechamento, obrigação e tentativas em Billing; reservas e evidências em Execution.

## 4. Persistência e entrega

1. O owner grava mudança local + linha Outbox no mesmo commit de domínio. O comando de diagnóstico também é persistido atomicamente com a abertura/checkpoint da OS.
2. Publicador lê Outbox e envia mensagem com ID estável; marca envio depois que a API de mensageria confirma. Falha entre envio e marcação duplica, não perde: consumer deduplica.
3. Consumer registra `messageId` na Inbox e aplica alteração local no mesmo commit; para resultado externo, persiste estado pendente/desconhecido antes de iniciar/reconciliar a chamada externa.
4. Excluir/confirmar mensagem SQS só depois do commit local Inbox + fato + Outbox de resposta. Não confirmar antes do banco.
5. Retentativas transitórias usam backoff/jitter, limite de recebimentos e DLQ por destino lógico. Alertar sobre idade/profundidade da DLQ; redrive auditável preserva ID original depois de corrigir a causa.
6. Erro de schema incompatível é enviado para DLQ/quarentena com alerta; nunca descartar silenciosamente. Consumidor não aceita versão desconhecida como versão atual.
7. Reconciliação periódica compara checkpoints com consultas dos owners para comandos sem resultado; leitura do banco alheio não é reconciliação.

Uma Outbox/Inbox simples atende à garantia de entrega pelo menos uma vez; não há garantia exatamente uma vez. Inbox, chaves de deduplicação e resultados idempotentes são persistidos duravelmente no banco do serviço consumidor, protegidos por unicidade local. A retenção deve cobrir as janelas suportadas de retry, DLQ/redrive e reconciliação; duração exata e limites operacionais de retry ficam para configuração sem alterar a semântica. Nas mutações REST, o serviço owner persiste a `Idempotency-Key` ou identidade estável da operação, fingerprint do corpo lógico e resultado; efeito local, registro idempotente e Outbox são atômicos na transação local. Repetir a mesma identidade e corpo devolve o resultado persistido; reutilizar a identidade com corpo diferente conflita. Antes de chamada financeira externa, Billing persiste a tentativa estável como pendente; resultado desconhecido reconcilia a mesma tentativa e nunca autoriza nova identidade.

## 5. Compatibilidade de contratos

Campos opcionais aditivos podem ser introduzidos no schema v1 sem alterar semântica; consumidores ignoram campos opcionais desconhecidos. Não remover campo, alterar significado/unidade, tornar opcional obrigatório ou reutilizar enum em v1. Quebra incompatível recebe novo `messageType`/`schemaVersion`, período de leitura de ambas as versões e migração coordenada de produtor/consumidor. Eventos antigos válidos permanecem interpretáveis; nunca reescrever histórico Outbox para satisfazer uma nova versão.

## 6. Saga de publicação e decisão humana

1. `POST /atendimento/api/v1/orders` grava OS `RECEBIDA`, checkpoint da Saga de publicação e `execution.diagnosis.start` com IDs/correlação estáveis. Retorna sem esperar os demais serviços.
2. Execution persiste começo do diagnóstico e publica `execution.diagnosis.started`; Atendimento só então muda para `EM_DIAGNOSTICO`.
3. Técnico conclui o diagnóstico em Execution. O commit local publica laudo/referências e `execution.diagnosis.completed`; Atendimento só muda para `AGUARDANDO_ORCAMENTO` após consumir o fato.
4. Atendimento grava `billing.quote.publish` para revisão principal e checkpoint antes do envio. Billing grava orçamento visível para decisão e publica `billing.quote.available` após o commit.
5. Atendimento consome a disponibilidade, avança a `AGUARDANDO_APROVACAO`, encerra Saga de publicação e grava o checkpoint humano durável. A interface lê/decide por rotas de Atendimento, que encaminham ao owner Billing com contexto de identidade; não pode decidir antes do checkpoint.
6. Billing persiste a decisão do usuário e publica `billing.quote.decision-recorded.v1` com `APPROVE` ou `REJECT`, revisão e compromisso. Atendimento encerra checkpoint. Principal recusado antes de qualquer reparo termina `ENCERRADA_SEM_REPARO`; principal aprovado avança `AGUARDANDO_EXECUCAO`. Recusa não cria cobrança.
7. Cada adicional aprovado abre checkpoint e Saga próprios, sem regredir `EM_EXECUCAO`; adicional pendente não cria estado global e bloqueia fechamento. Execution publica `execution.additional-work.proposed.v1`; Atendimento usa `sourceReference.kind=ADDITIONAL_WORK` ao pedir orçamento adicional a Billing.

## 7. Saga de execução por compromisso aprovado

1. Billing publica decisão aprovada; Atendimento grava checkpoint por orçamento/compromisso e `execution.commitment.prepare` com `reservationId` estável e snapshot aprovado.
2. Execution confirma a reserva completa por filial antes do trabalho físico e publica `execution.commitment.preparation-result.v1` com o resultado da preparação. Falha definitiva publica rejeição somente sem reserva parcial residual; se limpeza é desconhecida, manter reconciliação.
3. Técnico começa trabalho por REST no owner Execution. Execution só confirma após validar reserva e autorização; publica `execution.work.started`. Atendimento só ao consumir o primeiro fato físico avança para `EM_EXECUCAO`.
4. Consumo de peças/insumos é uma escrita idempotente em Execution, com fato `execution.inventory.consumed` após o commit. Consumo/reparo é irreversível; falha posterior retoma para frente.
5. Conclusão de todos os trabalhos e evidências imutáveis em Execution gera `execution.commitment.completed` para Atendimento e Billing, com o `commitmentId` e a revisão aprovados. A Saga da unidade encerra somente após evidência confirmada.
6. Compensação: apenas depois de aborto definitivo e antes de início/consumo, Atendimento manda `execution.reservation.release`. Execution decide e confirma `released`; se houve início/consumo ou estado incerto, rejeita/aguarda reconciliação e preserva o fato.

## 8. Saga de fechamento, pagamento e entrega

1. Atendimento reúne exatamente todos os compromissos aprovados e revisões, valida fatos de conclusão/evidências recebidos de Execution, ausência de adicional pendente conhecida e grava checkpoint + `closureId` estável antes de enviar `billing.closure.freeze`.
2. Em uma transação **local de Billing**, comparar conjunto/revisões enviados com os compromissos autorizados no próprio Billing, verificar que as evidências de Execution chegaram pela Outbox/Inbox e cobrem cada compromisso/revisão, garantir ausência de adicionais pendentes, congelar escopo, criar única obrigação por `osId` e gravar Outbox. Não chamar outro banco/serviço dentro dessa transação.
3. `billing.closure.result.v1` com outcome CONFIRMED é o fato que permite Atendimento avançar a `FINALIZADA`. Conflito comercial definitivo não cria obrigação e exige reavaliação; falta de evidência ainda não consumida adia o comando sem declará-lo falho. Resultado sem resposta consulta `GET /billing/internal/v1/orders/{osId}/closures/{closureId}` e repete somente o mesmo comando/ID.
4. Billing mantém valores/revisões congelados na obrigação única. Tentativa usa `paymentAttemptId` estável. Outra tentativa só começa após tentativa precedente com resultado conclusivo `DECLINED` e elegibilidade confirmada por Billing. `PENDENTE` e `DESCONHECIDO` não são recusa; ambos exigem reconciliação pela mesma tentativa antes de qualquer nova tentativa. Nesta entrega, `MercadoPagoGateway` usa exclusivamente `SimulatedMercadoPagoGateway`, que simula aprovação, recusa, pendência e resultado desconhecido no formato compatível com respostas da API do Mercado Pago, sem chamadas externas. Apenas aprovação confirmada libera a guarda de entrega reparada.
5. Pagamento confirmado é fato de Billing e sinaliza o checkpoint, mas não substitui a consulta financeira síncrona imediatamente anterior à entrega. Atendimento chama GET autoritativo; apenas obrigação `CONCLUIDO` permite transferir veículo reparado.
6. Atendimento grava `handoverId`, valida novamente a filial e persiste transferência física. Se pagamento está pendente/desconhecido ou Billing está indisponível, não confirma entrega e mantém `FINALIZADA`. Retirada sem reparo segue endpoint distinto por `mode`, sem cobrança.
7. A Saga de fechamento termina só após a confirmação de transferência. Falha depois da transferência não reverte o fato físico; usar consulta e reconciliação auditável/para frente.

## 9. Conflito e recuperação

| Situação observada | Tratamento contratual |
|---|---|
| Mensagem HTTP/comando expirou sem resultado | Resultado desconhecido. Consultar owner por `osId` + ID estável; repetir mesmo ID/corpo. |
| Evento repetido | Inbox/ID de fato transforma em no-op e preserva resposta original. |
| Evento atrasado ou fora de ordem | Persistir fato idempotente e avaliar causalidade, revisão e estado; não regredir estado global. Lacuna não é perda presumida. |
| Conflito de revisão/conjunto comercial | Billing produz conflito definitivo; Atendimento reavalia fatos e não confirma fechamento com snapshot antigo. |
| Reserva não consumida, aborto definitivo | Somente Execution confirma compensação. Timeout nunca libera. |
| Consumo, reparo, pagamento ou entrega já confirmado | Recuperar para frente. Não simular rollback, estorno ou reversão física por falha técnica. |
| Pagamento `DESCONHECIDO` | Manter obrigação/tentativa, consultar/reconciliar com Billing; não criar tentativa nova e não entregar. |
| Evidência ainda não observada em Billing | `deferred`; aguardar/reconciliar Inbox e reenviar fechamento com mesmo `closureId`. |
| Evento fora do schema suportado | DLQ e alerta; corrigir compatibilidade e fazer redrive auditável. |
