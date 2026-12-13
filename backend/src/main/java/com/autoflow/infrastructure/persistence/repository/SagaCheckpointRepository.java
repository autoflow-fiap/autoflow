package com.autoflow.infrastructure.persistence.repository;

import com.autoflow.infrastructure.persistence.entity.saga.SagaCheckpointEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SagaCheckpointRepository extends JpaRepository<SagaCheckpointEntity, Long> {
    Optional<SagaCheckpointEntity> findBySagaId(UUID sagaId);

    List<SagaCheckpointEntity> findByOrdemServicoIdAndTipoSaga(Long ordemServicoId, String tipoSaga);

    List<SagaCheckpointEntity> findByTipoSagaAndStatusAndAtualizadoEmBefore(
            String tipoSaga, String status, LocalDateTime limite);
}
