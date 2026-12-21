package com.autoflow.infrastructure.messaging;

import com.autoflow.infrastructure.persistence.entity.integration.OutboxEntity;
import com.autoflow.infrastructure.persistence.repository.OutboxRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Publica a Outbox. Reivindica linhas com SKIP LOCKED (publicadores concorrentes não disputam a mesma
 * mensagem), marca enviado somente após confirmação do broker e persiste tentativa, erro e backoff.
 * Falha entre o envio e o commit pode duplicar; a Inbox do consumidor absorve a duplicata.
 */
@Slf4j
@Component
public class OutboxPublisher {
    private static final Duration BACKOFF_MAXIMO = Duration.ofMinutes(15);

    private final OutboxRepository outboxRepository;
    private final SqsClient sqsClient;
    private final Clock clock;
    private final Map<String, String> queueUrls;
    private final boolean enabled;
    private final int batchSize;
    private final int maxAttempts;
    private final long backoffBaseSeconds;

    public OutboxPublisher(
            OutboxRepository outboxRepository,
            SqsClient sqsClient,
            Clock clock,
            @Value("${app.sqs.execution-commands-url:}") String executionCommandsUrl,
            @Value("${app.sqs.billing-commands-url:}") String billingCommandsUrl,
            @Value("${app.sqs.atendimento-events-url:}") String atendimentoEventsUrl,
            @Value("${app.sqs.billing-execution-facts-url:}") String billingExecutionFactsUrl,
            @Value("${app.sqs.publisher.enabled:false}") boolean enabled,
            @Value("${app.sqs.publisher.batch-size:50}") int batchSize,
            @Value("${app.sqs.publisher.max-attempts:10}") int maxAttempts,
            @Value("${app.sqs.publisher.backoff-base-seconds:5}") long backoffBaseSeconds) {
        this.outboxRepository = outboxRepository;
        this.sqsClient = sqsClient;
        this.clock = clock;
        this.enabled = enabled;
        this.batchSize = batchSize;
        this.maxAttempts = maxAttempts;
        this.backoffBaseSeconds = backoffBaseSeconds;
        this.queueUrls = Map.of(
                "execution-commands", executionCommandsUrl,
                "billing-commands", billingCommandsUrl,
                "atendimento-events", atendimentoEventsUrl,
                "billing-execution-facts", billingExecutionFactsUrl
        );
    }

    @Scheduled(fixedDelayString = "${app.sqs.poll-delay-ms:1000}")
    @Transactional
    public void publishPendente() {
        if (!enabled) return;
        LocalDateTime agora = LocalDateTime.now(clock);
        for (OutboxEntity mensagem : outboxRepository.reivindicarPendentes(agora, batchSize)) {
            String queueUrl = queueUrls.get(mensagem.getDestinoFila());
            if (queueUrl == null || queueUrl.isBlank()) {
                registrarFalha(mensagem, agora, "URL SQS de destino não configurada: " + mensagem.getDestinoFila());
                continue;
            }
            try {
                sqsClient.sendMessage(SendMessageRequest.builder()
                        .queueUrl(queueUrl)
                        .messageBody(mensagem.getPayloadJson())
                        .build());
                mensagem.setEnviadoEm(LocalDateTime.now(clock));
                mensagem.setUltimoErro(null);
                mensagem.setProximoEnvioEm(null);
            } catch (RuntimeException exception) {
                registrarFalha(mensagem, agora, exception.getClass().getSimpleName() + ": " + exception.getMessage());
            }
        }
    }

    private void registrarFalha(OutboxEntity mensagem, LocalDateTime agora, String erro) {
        int tentativas = mensagem.getQuantidadeTentativasEnvio() + 1;
        mensagem.setQuantidadeTentativasEnvio(tentativas);
        mensagem.setUltimoErro(erro);
        if (tentativas >= maxAttempts) {
            mensagem.setQuarentenaEm(agora);
            log.error("Mensagem da Outbox em quarentena após {} tentativas messageId={} tipo={}: {}",
                    tentativas, mensagem.getMensagemId(), mensagem.getTipoMensagem(), erro);
            return;
        }
        mensagem.setProximoEnvioEm(agora.plus(backoff(tentativas)));
        log.warn("Falha ao publicar Outbox messageId={} tentativa={}: {}", mensagem.getMensagemId(), tentativas, erro);
    }

    private Duration backoff(int tentativa) {
        long segundos = backoffBaseSeconds * (1L << Math.min(tentativa - 1, 20));
        Duration base = Duration.ofSeconds(segundos);
        if (base.compareTo(BACKOFF_MAXIMO) > 0) base = BACKOFF_MAXIMO;
        long jitterMs = ThreadLocalRandom.current().nextLong(0, Math.max(1, base.toMillis() / 5));
        return base.plusMillis(jitterMs);
    }
}
