package com.autoflow.infrastructure.persistence.repository;

import com.autoflow.infrastructure.persistence.entity.integration.InboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface InboxRepository extends JpaRepository<InboxEntity, Long> {
    boolean existsByMensagemId(UUID mensagemId);

    Optional<InboxEntity> findByMensagemId(UUID mensagemId);
}
