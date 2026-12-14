package com.autoflow.infrastructure.messaging;

import com.autoflow.infrastructure.persistence.entity.saga.SagaCheckpointEntity;
import com.autoflow.infrastructure.persistence.repository.SagaCheckpointRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;

import static com.autoflow.infrastructure.messaging.SagaConstantes.*;

/** Reconcilia fechamentos DEFERRED repetindo o mesmo comando com o mesmo closureId (nunca cria outro). */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconciliadorFechamento {

    private final SagaCheckpointRepository checkpointRepository;
    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    @Value("${app.saga.reconciliation.enabled:true}")
    private boolean enabled;
    @Value("${app.saga.reconciliation.min-age-seconds:30}")
    private long idadeMinimaSegundos;

    @Scheduled(fixedDelayString = "${app.saga.reconciliation.poll-delay-ms:15000}")
    @Transactional
    public void reconciliar() {
        if (!enabled) return;
        LocalDateTime agora = LocalDateTime.now(clock);
        var adiados = checkpointRepository.findByTipoSagaAndStatusAndAtualizadoEmBefore(
                TIPO_FECHAMENTO_OS, STATUS_ADIADO, agora.minusSeconds(idadeMinimaSegundos));
        for (SagaCheckpointEntity checkpoint : adiados) {
            reenviar(checkpoint, agora);
        }
    }

    private void reenviar(SagaCheckpointEntity checkpoint, LocalDateTime agora) {
        try {
            JsonNode conteudo = objectMapper.readTree(checkpoint.getConteudoJson());
            Map<String, Object> comando = objectMapper.convertValue(
                    conteudo.path("comandoFechamento"), new TypeReference<Map<String, Object>>() { });
            if (comando == null || comando.isEmpty() || checkpoint.getIdFechamento() == null) {
                log.error("Checkpoint de fechamento sem comando para reconciliar sagaId={}", checkpoint.getSagaId());
                return;
            }
            outboxWriter.enfileirar(new OutboxWriter.Comando(DESTINO_BILLING_COMMANDS, "billing.closure.freeze.v1",
                    checkpoint.getOrdemServicoId(), checkpoint.getSagaId(), null, null,
                    "fechamento-" + checkpoint.getIdFechamento(), comando));
            checkpoint.setStatus(STATUS_AGUARDANDO_RESULTADO);
            checkpoint.setStep("FECHAMENTO_REENVIADO");
            checkpoint.setVersaoAgregado(checkpoint.getVersaoAgregado() + 1);
            checkpoint.setAtualizadoEm(agora);
            checkpointRepository.save(checkpoint);
        } catch (JsonProcessingException exception) {
            log.error("Conteúdo inválido no checkpoint de fechamento sagaId={}", checkpoint.getSagaId(), exception);
        }
    }
}
