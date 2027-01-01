# O segmento inicial do primeiro cenário é executado localmente até AGUARDANDO_APROVACAO em local/test_first_vertical_flow.py.
# Os cenários posteriores continuam especificando etapas ainda fora desta primeira fatia.

Feature: Primeiro fluxo vertical da OS com Sagas recuperáveis

  Background:
    Given existem as filiais autorizadas "branch-A" e "branch-B"
    And o usuário "attendant-A" está autorizado somente para "branch-A"
    And a OS e todos os seus comandos carregam branchId, correlationId e IDs estáveis

  Scenario: Fluxo principal da abertura à entrega reparada
    When Atendimento abre a OS na filial "branch-A" com uma Idempotency-Key
    Then a OS existe em "RECEBIDA" e o comando execution.diagnosis.start foi gravado na Outbox
    When Execution confirma execution.diagnosis.started
    Then Atendimento muda a OS para "EM_DIAGNOSTICO"
    When Execution confirma o diagnóstico concluído com linhas e preços de referência
    Then Atendimento muda a OS para "AGUARDANDO_ORCAMENTO" e publica billing.quote.publish
    When Billing confirma billing.quote.available
    Then Atendimento muda a OS para "AGUARDANDO_APROVACAO", encerra a Saga de publicação e persiste o checkpoint humano
    When o cliente aprova a mesma quoteRevision
    Then Billing persiste a decisão e emite commitmentId e commitmentRevision
    And Atendimento muda para "AGUARDANDO_EXECUCAO" e inicia a Saga daquele compromisso
    When Execution confirma reserva, início físico, consumo e conclusão com evidências
    Then o primeiro início físico muda a OS para "EM_EXECUCAO"
    And Billing observa a conclusão por compromisso/revisão
    When Atendimento envia billing.closure.freeze com closureId estável
    And Billing confirma escopo congelado, obrigação única e Outbox no mesmo commit local
    Then Atendimento muda para "FINALIZADA"
    When Billing confirma pagamento e Atendimento consulta Billing imediatamente antes da transferência
    And um atendente autorizado confirma handoverId na filial
    Then Atendimento persiste transferência e muda a OS para "ENTREGUE"
    And a Saga de fechamento é encerrada

  Scenario: Recusa do orçamento principal antes do reparo
    Given a OS está em "AGUARDANDO_APROVACAO" com checkpoint humano para o orçamento principal
    When o cliente recusa a mesma quoteRevision
    Then Billing confirma a recusa e Atendimento muda para "ENCERRADA_SEM_REPARO"
    And não existe compromisso executável nem obrigação de diagnóstico/reparo recusado
    When atendente autorizado registra a retirada física com mode "NO_REPAIR"
    Then a OS muda para "ENTREGUE_SEM_REPARO" sem consulta ou pagamento

  Scenario: Adicional aprovado inicia compromisso independente sem regredir estado global
    Given a OS está em "EM_EXECUCAO"
    When Execution solicita publicação de orçamento adicional
    And Billing confirma a disponibilidade e o cliente aprova sua revisão
    Then Atendimento inicia uma Saga para o novo commitmentId e commitmentRevision
    And o estado global permanece "EM_EXECUCAO"

  Scenario: Adicional recusado não é executado nem cobrado
    Given a OS está em "EM_EXECUCAO" com um orçamento adicional disponível
    When Billing confirma a recusa do adicional
    Then Execution não recebe comando de preparação para esse orçamento
    And o adicional recusado não integra a obrigação financeira
    And o estado global permanece "EM_EXECUCAO"

  Scenario: Adicional pendente bloqueia fechamento
    Given todos os compromissos aprovados têm conclusão e evidências confirmadas
    And Billing ainda tem uma decisão de orçamento adicional pendente
    When Atendimento envia billing.closure.freeze
    Then Billing responde outcome "CONFLICTED" com reasonCode "PENDENTE_ADDITIONAL"
    And nenhuma obrigação é criada e a OS não muda para "FINALIZADA"

  Scenario: Compensa reserva somente após aborto definitivo e antes de efeito físico
    Given Execution confirmou reservationId reservada para um compromisso
    And não existe fato de início físico ou consumo
    When uma falha definitiva aborta a unidade antes do trabalho
    And Atendimento envia execution.reservation.release
    Then Execution confirma outcome "RELEASED"
    And Atendimento registra a compensação no checkpoint
    But timeout ou resultado desconhecido nunca é interpretado como liberação

  Scenario: Comandos e eventos duplicados produzem um único efeito
    Given uma mensagem foi aplicada com sucesso e o Inbox persistiu seu messageId
    When a mesma mensagem é entregue novamente ou redriven com o mesmo messageId
    Then o consumidor devolve/reconhece o resultado persistido sem repetir o efeito
    And um comando de mesmo ID com corpo diferente é conflito explícito

  Scenario: Fechamento concorrente cria no máximo uma obrigação
    Given dois comandos de fechamento concorrentes apresentam closureIds diferentes
    And ambos apresentam o mesmo conjunto de compromissos válidos
    When Billing arbitra os dois comandos em transações locais concorrentes
    Then exatamente um closureId confirma a única obrigação da OS
    And o outro recebe resultado "CONFLICTED" sem criar obrigação adicional
    And retries do closureId confirmado retornam o mesmo resultado

  Scenario: Pagamento desconhecido exige reconciliação antes de nova tentativa
    Given Billing iniciou uma tentativa para a obrigação congelada
    When o simulador retorna resultado desconhecido após timeout
    Then Billing persiste outcome "DESCONHECIDO" e emite evento de reconciliação requerida
    And uma nova paymentAttemptId é rejeitada até resultado conclusivo e elegível
    And Atendimento não libera a entrega
    When Billing reconcilia a tentativa original pela mesma chave de idempotência
    Then Billing aplica o resultado encontrado à tentativa original sem criar outra obrigação

  Scenario: Pagamento pendente simulado permanece bloqueado e reconciliável
    Given Billing iniciou uma tentativa para a obrigação congelada
    When o simulador retorna status "in_process"
    Then Billing mantém a tentativa e a obrigação em "PENDENTE"
    And uma nova paymentAttemptId é rejeitada enquanto essa tentativa não for conclusiva
    When Billing consulta a mesma tentativa durante a reconciliação
    Then Billing mantém "PENDENTE" até obter um resultado conclusivo
    And Atendimento não libera a entrega

  Scenario: Pagamento aprovado simulado libera a guarda financeira
    Given Billing mantém uma obrigação congelada e única para a OS
    When o simulador retorna status "approved" para uma paymentAttemptId idempotente
    Then Billing confirma a tentativa e a obrigação existentes
    And a consulta financeira autoritativa permite que Atendimento avalie a entrega reparada

  Scenario: Recusa simulada permite nova tentativa na mesma obrigação
    Given Billing mantém uma obrigação congelada e única para a OS
    When o simulador retorna status "rejected" para uma paymentAttemptId idempotente
    Then Billing marca a tentativa como "DECLINED" e mantém a obrigação aberta
    And uma nova tentativa só pode ser criada para essa mesma obrigação

  Scenario: Entrega reparada sem pagamento confirmado fica bloqueada
    Given a OS está em "FINALIZADA"
    And Billing responde OPEN, DESCONHECIDO, NAO_CRIADO ou está indisponível
    When um atendente solicita a transferência física como "REPAIRED"
    Then Atendimento responde conflito/indisponibilidade sem gravar a entrega
    And a OS continua "FINALIZADA"

  Scenario: Usuário não atravessa a fronteira de filial
    Given "attendant-A" tem vínculo com "branch-A" e não com "branch-B"
    When "attendant-A" consulta, altera, consome estoque ou entrega recurso de "branch-B"
    Then o serviço proprietário responde 403 sem revelar dados nem aplicar mutação
    And X-Branch-Id não substitui a verificação de autorização

  Scenario: Versão de contrato incompatível vai para DLQ e não é descartada
    Given um consumidor aceita schemaVersion 1
    When recebe schemaVersion desconhecida
    Then não interpreta a mensagem como versão 1
    And a mensagem é isolada em DLQ/quarentena com alerta e redrive auditável após correção
