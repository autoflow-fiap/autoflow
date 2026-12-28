package com.autoflow.infrastructure.messaging;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

/**
 * Poller de atendimento-events. Apenas recebe; o processamento transacional ocorre em
 * {@link ProcessadorAcoesAtendimento} (outro bean, logo atravessa o proxy transacional).
 * A mensagem só é apagada do SQS depois do commit local. Falhas não apagam a mensagem:
 * ela volta após o visibility timeout e, ao esgotar o limite de recebimentos, segue para a DLQ.
 */
@Slf4j
@Component
public class AtendimentoEventConsumer {
    private final SqsClient sqsClient;
    private final ProcessadorAcoesAtendimento processador;
    private final String queueUrl;
    private final boolean enabled;

    public AtendimentoEventConsumer(
            SqsClient sqsClient,
            ProcessadorAcoesAtendimento processador,
            @Value("${app.sqs.atendimento-events-url:}") String queueUrl,
            @Value("${app.sqs.consumer.enabled:false}") boolean enabled) {
        this.sqsClient = sqsClient;
        this.processador = processador;
        this.queueUrl = queueUrl;
        this.enabled = enabled;
    }

    @Scheduled(fixedDelayString = "${app.sqs.poll-delay-ms:1000}")
    public void consumePENDENTE() {
        if (!enabled || queueUrl == null || queueUrl.isBlank()) return;
        var response = sqsClient.receiveMessage(ReceiveMessageRequest.builder()
                .queueUrl(queueUrl)
                .maxNumberOfMessages(10)
                .waitTimeSeconds(20)
                .build());
        for (Message mensagem : response.messages()) {
            tratar(mensagem);
        }
    }

    void tratar(Message mensagem) {
        try {
            var resultado = processador.processar(mensagem.body());
            confirmar(mensagem.receiptHandle());
            if (resultado == ProcessadorAcoesAtendimento.Resultado.DUPLICADA) {
                log.info("Mensagem duplicada confirmada sem reaplicar efeitos sqsMessageId={}", mensagem.messageId());
            }
        } catch (MensagemInvalidaException exception) {
            log.error("Mensagem permanentemente inválida; segue para DLQ após o limite de recebimentos "
                    + "sqsMessageId={}: {}", mensagem.messageId(), exception.getMessage());
        } catch (RuntimeException exception) {
            log.warn("Falha transitória ao processar mensagem; será reentregue sqsMessageId={}: {}",
                    mensagem.messageId(), exception.getMessage());
        }
    }

    private void confirmar(String receiptHandle) {
        sqsClient.deleteMessage(DeleteMessageRequest.builder()
                .queueUrl(queueUrl)
                .receiptHandle(receiptHandle)
                .build());
    }
}
