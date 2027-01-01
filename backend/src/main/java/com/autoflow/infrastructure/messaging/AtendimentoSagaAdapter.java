package com.autoflow.infrastructure.messaging;

import com.autoflow.application.gateway.AtendimentoSagaGateway;
import com.autoflow.infrastructure.messaging.enums.DestinoSagaEnum;
import com.autoflow.infrastructure.messaging.enums.StatusSagaEnum;
import com.autoflow.infrastructure.persistence.entity.saga.SagaCheckpointEntity;
import com.autoflow.infrastructure.persistence.repository.SagaCheckpointRepository;
import com.autoflow.infrastructure.persistence.entity.integration.OrdemServicoIdentityEntity;
import com.autoflow.infrastructure.persistence.repository.OrdemServicoIdentityRepository;
import org.springframework.beans.factory.annotation.Value;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Abertura da Saga de diagnóstico. MANDATORY: só executa dentro da transação que grava a OS,
 * garantindo OS + checkpoint + comando na Outbox atomicamente.
 */
@Component
@RequiredArgsConstructor
public class AtendimentoSagaAdapter implements AtendimentoSagaGateway {
    private final SagaCheckpointRepository checkpointRepository;
    private final OrdemServicoIdentityRepository identityRepository;
    private final OutboxWriter outboxWriter;
    private final Clock clock;
    @Value("${app.integration.default-branch-id}")
    private UUID defaultBranchId;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void iniciarSagaDeDiagnostico(Long ordemServicoId, List<Long> servicoIds, UUID requestedFilialId) {
        UUID osId = UUID.randomUUID();
        UUID filialId = requestedFilialId == null ? defaultBranchId : requestedFilialId;
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        LocalDateTime agora = LocalDateTime.now(clock);

        OrdemServicoIdentityEntity identity = new OrdemServicoIdentityEntity();
        identity.setOrdemServicoId(ordemServicoId);
        identity.setOsId(osId);
        identity.setFilialId(filialId);
        identity.setCriadoEm(agora);
        identityRepository.save(identity);

        SagaCheckpointEntity checkpoint = new SagaCheckpointEntity();
        checkpoint.setSagaId(sagaId);
        checkpoint.setOrdemServicoId(ordemServicoId);
        checkpoint.setTipoSaga(SagaConstantes.TIPO_PUBLICACAO_ORCAMENTO);
        checkpoint.setStatus(StatusSagaEnum.AGUARDANDO_RESULTADO.getValor());
        checkpoint.setStep("DIAGNOSTICO_SOLICITADO");
        checkpoint.setVersaoAgregado(1);
        checkpoint.setCriadoEm(agora);
        checkpoint.setAtualizadoEm(agora);
        checkpointRepository.save(checkpoint);

        Map<String, Object> payload = new LinkedHashMap<>();
        UUID diagnosticoId = UUID.randomUUID();
        payload.put("diagnosticoId", diagnosticoId.toString());

        outboxWriter.enfileirar(new OutboxWriter.Comando(
                DestinoSagaEnum.EXECUTION_COMMANDS.getFila(), "execution.diagnosis.start.v1",
                ordemServicoId, sagaId, correlationId, null,
                "diagnostico-inicio-" + ordemServicoId, payload, osId, filialId,
                "serviceOrder", osId, 1L));
    }
}
