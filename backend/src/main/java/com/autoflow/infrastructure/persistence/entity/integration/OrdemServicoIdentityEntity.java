package com.autoflow.infrastructure.persistence.entity.integration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "integration_order_identity")
@Getter
@Setter
@NoArgsConstructor
public class OrdemServicoIdentityEntity {
    @Id
    @Column(name = "ordem_servico_id", nullable = false)
    private Long ordemServicoId;

    @Column(name = "os_id", nullable = false, unique = true)
    private UUID osId;

    @Column(name = "filial_id", nullable = false)
    private UUID filialId;

    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;
}
