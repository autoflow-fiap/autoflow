package com.autoflow.infrastructure.persistence.repository;

import com.autoflow.infrastructure.persistence.entity.ordemservico.IdempotenciaAberturaOsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface IdempotenciaAberturaOsRepository extends JpaRepository<IdempotenciaAberturaOsEntity, String> {

    /**
     * Lock de transação por chave: duas aberturas com a mesma chave são serializadas.
     */
    @Query(value = "SELECT CAST(1 AS integer) FROM (SELECT pg_advisory_xact_lock(hashtextextended(:chave, 0))) bloqueio",
            nativeQuery = true)
    void bloquearChave(@Param("chave") String chave);
}
