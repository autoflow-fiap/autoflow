package com.autoflow.infrastructure.messaging;

import com.autoflow.infrastructure.persistence.entity.integration.OutboxEntity;
import com.autoflow.infrastructure.persistence.repository.OutboxRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Grava comandos na Outbox. Só executa dentro da transação local que altera o agregado,
 * de modo que a mensagem e a mutação sejam atômicas.
 */
@Component
@RequiredArgsConstructor
public class OutboxWriter {

    public static final String SERVICO_ORIGEM = "atendimento";
    public static final String TIPO_AGREGADO = "serviceOrder";

    private final OutboxRepository outboxRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public record Comando(String destino, String tipoMensagem, Long ordemServicoId, UUID sagaId,
                          UUID correlationId, UUID idCausadora, String chaveIdempotencia,
                          Map<String, Object> payload) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enfileirar(Comando comando) {
        UUID mensagemId = UUID.randomUUID();
        UUID correlationId = comando.correlationId() != null ? comando.correlationId() : UUID.randomUUID();
        UUID idCausadora = comando.idCausadora() != null ? comando.idCausadora() : mensagemId;
        String idAgregado = Long.toString(comando.ordemServicoId());
        long sequencia = outboxRepository.proximaSequencia(TIPO_AGREGADO, idAgregado);
        LocalDateTime agora = LocalDateTime.now(clock);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("naturezaMensagem", "command");
        envelope.put("tipoMensagem", comando.tipoMensagem());
        envelope.put("versaoEsquema", 1);
        envelope.put("mensagemId", mensagemId.toString());
        envelope.put("servicoOrigem", SERVICO_ORIGEM);
        envelope.put("ordemServicoId", idAgregado);
        envelope.put("correlationId", correlationId.toString());
        envelope.put("idCausadora", idCausadora.toString());
        envelope.put("sagaId", comando.sagaId().toString());
        envelope.put("chaveIdempotencia", comando.chaveIdempotencia());
        envelope.put("tipoAgregado", TIPO_AGREGADO);
        envelope.put("idAgregado", idAgregado);
        envelope.put("versaoAgregado", sequencia);
        envelope.put("sequenciaPublicacao", sequencia);
        envelope.put("ocorridoEm", agora.atOffset(ZoneOffset.UTC).toString());
        envelope.put("payload", comando.payload());

        OutboxEntity mensagem = new OutboxEntity();
        mensagem.setMensagemId(mensagemId);
        mensagem.setDestinoFila(comando.destino());
        mensagem.setNaturezaMensagem("command");
        mensagem.setTipoMensagem(comando.tipoMensagem());
        mensagem.setCorrelationId(correlationId);
        mensagem.setIdCausadora(idCausadora);
        mensagem.setSagaId(comando.sagaId());
        mensagem.setTipoAgregado(TIPO_AGREGADO);
        mensagem.setIdAgregado(idAgregado);
        mensagem.setVersaoAgregado(sequencia);
        mensagem.setSequenciaPublicacao(sequencia);
        mensagem.setPayloadJson(serializar(envelope));
        mensagem.setQuantidadeTentativasEnvio(0);
        mensagem.setCriadoEm(agora);
        outboxRepository.save(mensagem);
        return mensagemId;
    }

    private String serializar(Map<String, Object> envelope) {
        try {
            return objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Não foi possível serializar a mensagem de integração", exception);
        }
    }
}
