package com.autoflow.infrastructure.persistence.entity.ordemservico;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "idempotencia_abertura_os")
@Getter
@Setter
@NoArgsConstructor
public class IdempotenciaAberturaOsEntity {
    @Id
    @Column(name = "chave", length = 100)
    private String chave;
    @Column(name = "hash_conteudo", nullable = false, length = 64)
    private String hashConteudo;
    @Column(name = "ordem_servico_id", nullable = false)
    private Long ordemServicoId;
    @Column(name = "criado_em", nullable = false)
    private LocalDateTime criadoEm;
}
