package com.autoflow.infrastructure.persistence.entity.integration;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "integration_outbox")
@Getter
@Setter
@NoArgsConstructor
public class OutboxEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;
    @Column(name = "mensagem_id", nullable = false, unique = true)
    private UUID mensagemId;
    @Column(name = "destino_fila", nullable = false)
    private String destinoFila;
    @Column(name = "natureza_mensagem", nullable = false)
    private String naturezaMensagem;
    @Column(name = "tipo_mensagem", nullable = false)
    private String tipoMensagem;
    @Column(name = "correlation_id")
    private UUID correlationId;
    @Column(name = "id_causadora")
    private UUID idCausadora;
    @Column(name = "saga_id")
    private UUID sagaId;
    @Column(name = "tipo_agregado", nullable = false)
    private String tipoAgregado;
    @Column(name = "id_agregado", nullable = false)
    private String idAgregado;
    @Column(name = "versao_agregado", nullable = false)
    private long versaoAgregado;
    @Column(name = "sequencia_publicacao", nullable = false)
    private long sequenciaPublicacao;
    @Column(name = "payload_json", nullable = false, columnDefinition = "text")
    private String payloadJson;
    @Column(name = "enviado_em")
    private LocalDateTime enviadoEm;
    @Column(name = "quantidade_tentativas_envio", nullable = false)
    private int quantidadeTentativasEnvio;
    @Column(name = "ultimo_erro", columnDefinition = "text")
    private String ultimoErro;
    @Column(name = "proximo_envio_em")
    private LocalDateTime proximoEnvioEm;
    @Column(name = "quarentena_em")
    private LocalDateTime quarentenaEm;
    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;
}
