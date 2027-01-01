# Sagas e consistência distribuída

**Status:** representação das Sagas aprovadas. Mensagens, operações e correlações são conceituais; F4-02 formalizará os contratos. Checkpoints pertencem ao módulo interno de Atendimento/OS e são distintos do estado global.

## 1. Saga de publicação do orçamento principal e checkpoint de decisão humana

```mermaid
sequenceDiagram
    participant OS as Atendimento/OS e módulo Saga
    participant Execution
    participant Billing
    actor Cliente

    OS->>OS: Persiste OS RECEBIDA e checkpoint de publicação
    OS-)Execution: Comando assíncrono para iniciar diagnóstico
    Execution--)OS: Fato confirmado de início
    OS->>OS: Avança estado global para EM_DIAGNOSTICO
    Execution--)OS: Fato confirmado de diagnóstico concluído
    OS->>OS: Avança estado global para AGUARDANDO_ORCAMENTO
    OS-)Billing: Comando assíncrono para publicar orçamento principal
    Billing->>Billing: Persiste e disponibiliza decisão comercial
    Billing--)OS: Fato confirmado de orçamento disponível
    OS->>OS: Avança estado global para AGUARDANDO_APROVACAO
    OS->>OS: Encerra a Saga de publicação do orçamento principal
    OS->>OS: Persiste checkpoint de espera por decisão humana
    Note over OS,Cliente: A Saga de publicação terminou. O checkpoint durável aguarda a decisão humana sem novo estado global ou fila durável central por OS.
    Cliente->>Billing: Aprova ou recusa por canal conceitual
    Billing--)OS: Fato confirmado da decisão e revisão
    alt Aprovado
        OS->>OS: Avança para AGUARDANDO_EXECUCAO
        OS->>OS: Encerra checkpoint humano e inicia Saga de execução por orçamento
    else Recusado antes de reparos
        OS->>OS: Encerra checkpoint e avança para ENCERRADA_SEM_REPARO
    end
```

O checkpoint da decisão humana é durável em Atendimento. Billing permanece autoridade do orçamento e da decisão. Não são definidos canal de decisão, endpoint, identificador de evento ou schema.

## 2. Saga de execução por orçamento aprovado

```mermaid
sequenceDiagram
    participant Billing
    participant OS as Atendimento/OS e módulo Saga
    participant Execution

    Billing--)OS: Fato confirmado de aprovação de um orçamento e revisão
    OS->>OS: Persiste checkpoint da unidade de execução por orçamento
    OS-)Execution: Comando assíncrono para executar compromissos aprovados
    Execution->>Execution: Reserva estoque atomicamente por unidade de trabalho e filial
    Execution--)OS: Fato confirmado de reserva
    Execution->>Execution: Inicia trabalho físico após reserva confirmada
    Execution--)OS: Fato confirmado do primeiro início físico
    OS->>OS: Se é o primeiro início físico, avança para EM_EXECUCAO
    Execution->>Execution: Executa os trabalhos aprovados
    Execution--)OS: Evidências operacionais imutáveis por compromisso e revisão
    OS->>OS: Confere causalidade, filial e cobertura dos compromissos
    OS->>OS: Marca checkpoint desta unidade concluído
```

Cada orçamento aprovado — principal ou adicional — é uma unidade própria da Saga; os trabalhos do mesmo orçamento seguem juntos. O estado global só avança para `EM_EXECUCAO` no primeiro início físico. Esperas, trabalho parcial, adicionais pendentes e recuperação mantêm esse marco.

## 3. Saga de fechamento por OS

```mermaid
sequenceDiagram
    participant OS as Atendimento/OS e módulo Saga
    participant Billing
    participant MP as SimulatedMercadoPagoGateway interno ao Billing
    actor Atendente as Atendente autorizado pela filial

    OS->>OS: Verifica compromissos aprovados e evidências por revisão
    OS->>OS: Bloqueia o fechamento se houver adicional pendente
    OS->>OS: Persiste checkpoint de fechamento e closureId estável
    OS-)Billing: Comando conceitual de fechar escopo esperado com closureId
    Billing->>Billing: Uma transação local revalida revisões, evidências e decisões pendentes
    Billing->>Billing: Congela escopo, persiste closureId, obrigação única e Outbox atomicamente
    Note right of Billing: Nenhuma transação distribuída nem acesso ao banco de Execution
    Billing--)OS: Fato confirmado de fechamento comercial via Outbox
    OS->>OS: Avança estado global para FINALIZADA
    Billing->>MP: Simula pagamento e reconciliação
    OS->>Billing: Consulta financeira autoritativa imediatamente antes da entrega reparada (REST síncrono)
    Billing-->>OS: Pagamento confirmado ou ainda pendente/desconhecido
    alt Pagamento confirmado
        Atendente->>OS: Confirma a transferência física na filial
        OS->>OS: Valida autorização da filial e registra a transferência física
        OS->>OS: Avança estado global para ENTREGUE
        OS->>OS: Encerra a Saga de fechamento por OS após a entrega física confirmada
    else Pagamento pendente, desconhecido ou consulta indisponível
        Note right of OS: Permanece FINALIZADA. Entrega reparada bloqueada e Saga de fechamento ainda não concluída.
    end
```

Billing confere evidências imutáveis recebidas sem ler o armazenamento de Execution. O fechamento transacional congela apenas o ownership comercial de Billing; checkpoints e estado global continuam em Atendimento. O fato financeiro é consultado imediatamente antes da entrega reparada, e a Saga de fechamento só termina após a transferência física confirmada e autorizada. Pagamento confirmado e transferência física não são uma transação única. F4-02 definirá como as evidências e os fatos de fechamento cruzam a fronteira, sem alterar essas invariantes.

## 4. Compensação após reserva confirmada, antes do consumo

```mermaid
sequenceDiagram
    participant OS as Atendimento/OS e módulo Saga
    participant Execution

    OS-)Execution: Comando assíncrono de preparação da unidade aprovada
    Execution->>Execution: Reserva estoque por filial e unidade de trabalho
    Execution--)OS: Confirmação de reserva
    Note over OS,Execution: Ocorre falha definitiva antes de consumo ou reparo físico
    OS-)Execution: Pedido conceitual de liberação da reserva
    Execution->>Execution: Verifica que a reserva segue não consumida
    alt Liberação confirmada pelo serviço proprietário
        Execution->>Execution: Libera reserva no próprio armazenamento
        Execution--)OS: Fato confirmado de liberação
        OS->>OS: Registra compensação no checkpoint da Saga
    else Timeout, resposta perdida ou estado incerto
        Note over OS,Execution: Sem confirmação conclusiva. Timeout ou ausência de resposta não provam liberação.
        OS-)Execution: Pedido conceitual de reconciliação
        Execution--)OS: Resultado autoritativo da reserva
        OS->>OS: Mantém resultado incerto e reconcilia com Execution
        Note right of OS: Não considerar a reserva liberada por timeout ou ausência de resposta
    end
```

Esta compensação só se aplica depois de reserva confirmada, aborto definitivo e prova de que ainda não houve consumo nem reparo. Execution é o único serviço que confirma a liberação. O checkpoint da Saga não introduz estado global de falha ou estoque.

## 5. Recuperação para frente após efeito irreversível

```mermaid
sequenceDiagram
    participant OS as Atendimento/OS e módulo Saga
    participant Owner as Serviço proprietário do efeito
    actor Operador as Operador autorizado

    OS->>Owner: Comando conceitual de trabalho, fechamento ou entrega
    Owner--)OS: Fato confirmado de efeito irreversível
    Note right of Owner: Exemplos: consumo/reparo físico, pagamento confirmado ou transferência física
    OS->>OS: Persiste fato/checkpoint e tenta próximo passo idempotente
    Note over OS,Owner: Ocorre falha técnica, timeout ou resposta perdida após o efeito
    OS->>Owner: Consulta/reconcilia o fato com sua autoridade
    Owner-->>OS: Estado autoritativo, quando consultável pelo contrato
    alt Efeito confirmado
        OS->>OS: Retoma passos pendentes para frente. Não desfaz o fato
        Note over OS,Owner: Não há compensação fictícia, reversão de reparo ou reembolso automático por falha técnica
    else Conflito ou evidência insuficiente
        OS->>Operador: Solicita reconciliação auditável quando necessária
        Operador->>OS: Registra intervenção e decisão autorizada
        OS->>OS: Atualiza checkpoint e prossegue para frente
    end
```

Efeitos físicos, pagamento confirmado e transferência não são apagados por falha posterior. A recuperação atualiza fatos e completa o fluxo pendente; intervenções deixam trilha auditável. Nenhum estado global adicional é criado para representar falha ou recuperação.

## 6. Fechamento comercial concorrente com alteração de orçamento

```mermaid
sequenceDiagram
    participant OS as Atendimento/OS e módulo Saga
    participant Billing
    actor Solicitante as Cliente ou atendente autorizado

    OS-)Billing: Comando assíncrono conceitual de fechamento com closureId estável
    Solicitante->>Billing: Alteração comercial ordinária concorrente
    alt Alteração comercial confirma primeiro
        Billing->>Billing: Persiste a alteração na transação local
        Billing->>Billing: Revalida revisão, conjunto esperado e evidências do fechamento
        Billing--)OS: Conflito explícito. Não congela nem cria obrigação
        OS->>OS: Reavalia guardas e evidências antes de continuar
    else Fechamento confirma primeiro
        Billing->>Billing: Revalida condições e congela o comercial
        Billing->>Billing: Persiste closureId, obrigação única e Outbox no mesmo commit local
        Billing--)OS: Fato confirmado de fechamento
        Solicitante->>Billing: Alteração comercial ordinária posterior
        Billing-->>Solicitante: Rejeita porque o escopo está congelado
    end
    Note over OS,Billing: Retry do mesmo fechamento reutiliza closureId. Não há transação distribuída ou fila durável central por OS.
```

A disputa é arbitrada dentro de Billing, autoridade dos dados comerciais. Se a alteração vence, Atendimento precisa reavaliar os critérios antes de fechar. Se o congelamento vence, alterações ordinárias posteriores são rejeitadas. A transação local não representa atomicidade entre serviços.

## Referências

- [ADR-005 — Saga orquestrada](../../adr/ADR-005-saga-orquestrada.md), [ADR-006 — módulo em Atendimento](../../adr/ADR-006-coordenador-no-atendimento-os.md), [ADR-007 — ciclo e fechamento](../../adr/ADR-007-ciclo-global-e-fechamento-comercial.md) e [ADR-008 — recuperação](../../adr/ADR-008-sagas-e-recuperacao.md).
- [ADR-009 — integração e persistência](../../adr/ADR-009-persistencia-integracao-pagamento.md) e [regras funcionais](../../requisitos-funcionais-fase-4.md).
