# Fluxos funcionais da Fase 4

**Status:** visão funcional alinhada às regras aprovadas. Estados globais, operações, comandos e fatos aqui representados não constituem contratos de API. F4-02 formalizará os contratos técnicos.

## 1. Máquina de estados global da OS

```mermaid
stateDiagram-v2
    [*] --> RECEBIDA
    RECEBIDA --> EM_DIAGNOSTICO: Execution confirma início
    EM_DIAGNOSTICO --> AGUARDANDO_ORCAMENTO: diagnóstico concluído
    AGUARDANDO_ORCAMENTO --> AGUARDANDO_APROVACAO: Billing disponibiliza orçamento principal
    AGUARDANDO_APROVACAO --> AGUARDANDO_EXECUCAO: orçamento principal aprovado
    AGUARDANDO_APROVACAO --> ENCERRADA_SEM_REPARO: recusa antes de reparos
    AGUARDANDO_EXECUCAO --> EM_EXECUCAO: primeiro trabalho físico iniciado
    EM_EXECUCAO --> EM_EXECUCAO: espera, retomada, adicional ou recuperação
    EM_EXECUCAO --> FINALIZADA: evidências completas e fechamento comercial confirmado
    FINALIZADA --> FINALIZADA: pagamento pendente, recusado ou desconhecido
    FINALIZADA --> ENTREGUE: confirmação financeira autoritativa e transferência física confirmada por atendente autorizado da filial
    ENCERRADA_SEM_REPARO --> ENTREGUE_SEM_REPARO: retirada física confirmada por atendente autorizado da filial
```

Estes são exatamente os dez marcos globais de Atendimento/OS. `FINALIZADA` não é um estado de pagamento e permanece até a transferência física. `ENCERRADA_SEM_REPARO` não confirma retirada. Não há estados globais para pagamento, falha técnica, estoque, espera por peças ou adicional pendente; esses fatos permanecem nos serviços proprietários. Transições não listadas são proibidas no fluxo inicial.

## 2. Sequência do fluxo principal da OS

```mermaid
sequenceDiagram
    actor Atendente as Atendente autorizado pela filial
    actor Cliente
    participant SPA as Angular SPA única
    participant Gateway as API Gateway
    participant OS as Atendimento/OS e módulo Saga
    participant Execution
    participant Billing
    participant MP as SimulatedMercadoPagoGateway interno ao Billing

    Atendente->>SPA: Inicia abertura da OS e informa filial
    SPA->>Gateway: Solicitação conceitual de abertura (REST)
    Gateway->>OS: Operação de abertura (REST síncrono)
    OS->>OS: Persiste OS e marco RECEBIDA
    OS-)Execution: Comando assíncrono para iniciar diagnóstico
    Execution--)OS: Fato confirmado de início do diagnóstico
    OS->>OS: Avança para EM_DIAGNOSTICO
    Execution--)OS: Fato confirmado de diagnóstico concluído
    OS->>OS: Avança para AGUARDANDO_ORCAMENTO
    OS-)Billing: Comando assíncrono para publicar orçamento principal
    Billing--)OS: Fato confirmado de orçamento disponível
    OS->>OS: Avança para AGUARDANDO_APROVACAO
    Cliente->>SPA: Decide orçamento
    SPA->>Gateway: Decisão conceitual (REST)
    Gateway->>Billing: Registra decisão comercial
    alt Cliente aprova
        Billing--)OS: Fato confirmado de aprovação e revisão
        OS->>OS: Avança para AGUARDANDO_EXECUCAO
        OS-)Execution: Inicia Saga de execução daquele orçamento aprovado
        Execution--)OS: Fato confirmado do primeiro início físico
        OS->>OS: Avança para EM_EXECUCAO
        Execution--)OS: Evidências de conclusão do trabalho
        OS-)Billing: Comando conceitual de fechamento por OS e closureId
        Billing->>Billing: Transação local congela escopo e persiste obrigação e Outbox
        Billing--)OS: Fato confirmado do fechamento comercial
        OS->>OS: Avança para FINALIZADA
        Billing->>MP: Simula pagamento e reconciliação
        OS->>Billing: Consulta financeira autoritativa imediatamente antes da entrega reparada (REST síncrono)
        Billing-->>OS: Confirmação financeira ou estado ainda não confirmado
        alt Pagamento confirmado
            Atendente->>SPA: Confirma a transferência física na filial
            SPA->>Gateway: Confirmação conceitual de entrega (REST)
            Gateway->>OS: Valida autorização da filial e registra a transferência física
            OS->>OS: Avança para ENTREGUE
        else Pagamento pendente, desconhecido ou consulta indisponível
            Note right of OS: Permanece FINALIZADA. Entrega reparada bloqueada.
        end
    else Cliente recusa
        Billing--)OS: Fato confirmado de recusa do orçamento principal
        OS->>OS: Avança para ENCERRADA_SEM_REPARO
    end
```

O pagamento e a reconciliação pertencem a Billing e não criam marco global. `ENTREGUE` exige confirmação financeira autoritativa de Billing, confirmação da transferência física e autorização da filial para o atendente que registra a entrega. A consulta REST ocorre imediatamente antes da confirmação da entrega reparada; uma resposta pendente, desconhecida ou indisponível bloqueia a entrega. A transferência física não compõe uma transação atômica com o pagamento ou com o estado global.

## 3. Recusa do orçamento principal e retirada sem reparo

```mermaid
sequenceDiagram
    actor Cliente
    actor Atendente as Atendente autorizado pela filial
    participant SPA as Angular SPA única
    participant Gateway as API Gateway
    participant Billing
    participant OS as Atendimento/OS

    Note over OS,Billing: Estado global atual: AGUARDANDO_APROVACAO
    Cliente->>SPA: Recusa orçamento principal
    SPA->>Gateway: Decisão conceitual (REST)
    Gateway->>Billing: Registra recusa comercial
    Billing->>Billing: Persiste decisão. Diagnóstico e item recusado não geram cobrança
    Billing--)OS: Fato confirmado de recusa anterior a reparos
    OS->>OS: Avança para ENCERRADA_SEM_REPARO
    Note right of OS: Encerramento não significa retirada física
    Atendente->>SPA: Confirma a retirada física na filial
    SPA->>Gateway: Confirmação conceitual de retirada (REST)
    Gateway->>OS: Valida autorização da filial e registra a retirada física
    OS->>OS: Avança para ENTREGUE_SEM_REPARO
    Note over OS,Billing: Não há cobrança de diagnóstico nem do reparo recusado. Retirada sem reparo não exige pagamento.
```

`ENTREGUE_SEM_REPARO` exige confirmação da retirada física por atendente autorizado pela filial. O encerramento comercial do orçamento recusado permanece distinto da retirada; não há cobrança de diagnóstico ou do reparo recusado.

## 4. Adicionais durante a execução

```mermaid
sequenceDiagram
    participant Execution
    participant OS as Atendimento/OS e módulo Saga
    participant Billing
    actor Cliente
    participant SPA as Angular SPA única
    participant Gateway as API Gateway

    Note over OS,Execution: A OS já está em EM_EXECUCAO
    Execution--)OS: Fato conceitual: há necessidade de orçamento adicional
    OS-)Billing: Comando assíncrono para publicar orçamento adicional
    Billing--)OS: Fato confirmado de orçamento adicional disponível
    Cliente->>SPA: Decide o adicional
    SPA->>Gateway: Decisão conceitual (REST)
    Gateway->>Billing: Registra decisão comercial
    alt Adicional aprovado
        Billing--)OS: Fato confirmado de aprovação e revisão
        OS-)Execution: Inicia unidade de execução para o orçamento aprovado
        Execution--)OS: Fatos de trabalho e evidências do adicional
    else Adicional recusado
        Billing--)OS: Fato confirmado de recusa
        Note right of Execution: Nenhum trabalho ou cobrança do item recusado
    end
    Note right of OS: O marco global permanece EM_EXECUCAO. Adicional pendente bloqueia fechamento sem criar estado global.
```

Um adicional aprovado tem sua própria unidade de execução e só entra na obrigação consolidada se for concluído e estiver entre os compromissos congelados. Um adicional recusado não é executado nem cobrado. A representação não cria um estado global para adicional.

## Referências

- [Regras funcionais](../../requisitos-funcionais-fase-4.md) e [ADR-007](../../adr/ADR-007-ciclo-global-e-fechamento-comercial.md).
- [ADR-004 — cobrança consolidada](../../adr/ADR-004-cobranca-unica-por-os.md).
