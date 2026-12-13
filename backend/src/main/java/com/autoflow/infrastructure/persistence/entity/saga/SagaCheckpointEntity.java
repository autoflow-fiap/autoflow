package com.autoflow.infrastructure.persistence.entity.saga;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "saga_checkpoint")
@Getter
@Setter
@NoArgsConstructor
public class SagaCheckpointEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true)
    private UUID sagaId;
    @Column(name = "ordem_servico_id", nullable = false)
    private Long ordemServicoId;
    @Column(name = "tipo_saga", nullable = false)
    private String tipoSaga;
    @Column(name = "status", nullable = false)
    private String status;
    @Column(name = "step", nullable = false)
    private String step;
    @Column(name = "epoca_gate")
    private Integer epocaGate;
    @Column(name = "id_cerca")
    private UUID idCerca;
    @Column(name = "id_fechamento")
    private UUID idFechamento;
    @Column(name = "conteudo_json", columnDefinition = "text")
    private String conteudoJson;
    @Column(name = "versao_agregado", nullable = false)
    private long versaoAgregado = 1;
    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;
    @Column(name = "atualizado_em", nullable = false)
    private LocalDateTime atualizadoEm;
}
