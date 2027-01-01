package com.autoflow.infrastructure.persistence.repository;

import com.autoflow.infrastructure.persistence.entity.integration.OrdemServicoIdentityEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrdemServicoIdentityRepository extends JpaRepository<OrdemServicoIdentityEntity, Long> {
    Optional<OrdemServicoIdentityEntity> findByOsId(UUID osId);
}
