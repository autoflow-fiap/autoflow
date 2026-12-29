package com.autoflow.infrastructure.persistence.repository;

import com.autoflow.infrastructure.persistence.entity.ordemservico.OrdemServicoEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;


public interface OrdemServicoRepository extends JpaRepository<OrdemServicoEntity, Long>, JpaSpecificationExecutor<OrdemServicoEntity> {

    List<OrdemServicoEntity> findByCliente_IdOrderByDataAberturaDesc(Long clienteId);

    List<OrdemServicoEntity> findAllByOrderByDataAberturaDesc();

    Optional<OrdemServicoEntity> findByNumeroOs(String numeroOs);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select os from OrdemServicoEntity os where os.numeroOs = :numeroOs")
    Optional<OrdemServicoEntity> findByNumeroOsForUpdate(@Param("numeroOs") String numeroOs);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select os from OrdemServicoEntity os where os.id = :id")
    Optional<OrdemServicoEntity> findByIdForUpdate(@Param("id") Long id);

    @Query(value = """
            SELECT
                COUNT(*) AS quantidadeOrdensFinalizadas,
                AVG(EXTRACT(EPOCH FROM (finalizada_em - execucao_iniciada_em))) AS tempoMedioSegundos
            FROM ordem_servico
            WHERE status IN ('FINALIZADA', 'ENTREGUE')
              AND execucao_iniciada_em IS NOT NULL
              AND finalizada_em IS NOT NULL
            """, nativeQuery = true)
    TempoMedioOrdemServicoProjection calcularTempoMedioFinalizacao();

    Optional<OrdemServicoEntity> findByAcompanhamentoTokenHash(
            String acompanhamentoTokenHash
    );

}
