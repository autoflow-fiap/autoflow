package com.autoflow.infrastructure.persistence.entity.integration;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "integration_inbox")
@Getter
@Setter
@NoArgsConstructor
public class InboxEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "mensagem_id", nullable = false, unique = true)
    private UUID mensagemId;
    @Column(name = "tipo_mensagem", nullable = false)
    private String tipoMensagem;
    @Column(name = "servico_origem", nullable = false)
    private String servicoOrigem;
    @Column(name = "correlation_id")
    private UUID correlationId;
    @Column(name = "saga_id")
    private UUID sagaId;
    @Column(name = "hash_conteudo", nullable = false)
    private String hashConteudo;
    @Column(name = "processado_em", nullable = false)
    private LocalDateTime processadoEm;
    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;
}
