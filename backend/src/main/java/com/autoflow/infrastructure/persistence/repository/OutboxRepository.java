package com.autoflow.infrastructure.persistence.repository;

import com.autoflow.infrastructure.persistence.entity.integration.OutboxEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEntity, Long> {

    boolean existsByMensagemId(UUID mensagemId);

    @Query("select coalesce(max(o.sequenciaPublicacao), 0) + 1 from OutboxEntity o "
            + "where o.tipoAgregado = :tipo and o.idAgregado = :id")
    long proximaSequencia(@Param("tipo") String tipoAgregado, @Param("id") String idAgregado);

    /** Reivindica mensagens elegíveis; SKIP LOCKED evita que publicadores concorrentes disputem a mesma linha. */
    @Query(value = """
            SELECT * FROM integration_outbox
             WHERE enviado_em IS NULL
               AND quarentena_em IS NULL
               AND (proximo_envio_em IS NULL OR proximo_envio_em <= :agora)
             ORDER BY criado_em, id
             LIMIT :limite
               FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEntity> reivindicarPendentes(@Param("agora") LocalDateTime agora, @Param("limite") int limite);

    long countByQuarentenaEmIsNotNullAndEnviadoEmIsNull();
}
