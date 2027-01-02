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
                          Map<String, Object> payload, UUID osId, UUID filialId, String tipoAgregado,
                          UUID idAgregado, Long versaoAgregado) {
        public Comando(String destino, String tipoMensagem, Long ordemServicoId, UUID sagaId,
                       UUID correlationId, UUID idCausadora, String chaveIdempotencia,
                       Map<String, Object> payload) {
            this(destino, tipoMensagem, ordemServicoId, sagaId, correlationId, idCausadora,
                    chaveIdempotencia, payload, null, null, null, null, null);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID enfileirar(Comando comando) {
        UUID mensagemId = UUID.randomUUID();
        UUID correlationId = comando.correlationId() != null ? comando.correlationId() : UUID.randomUUID();
        UUID idCausadora = comando.idCausadora() != null ? comando.idCausadora() : mensagemId;
        boolean contratoComIdentidade = comando.osId() != null && comando.filialId() != null;
        String tipoAgregado = contratoComIdentidade && comando.tipoAgregado() != null
                ? comando.tipoAgregado() : TIPO_AGREGADO;
        String idAgregado = contratoComIdentidade && comando.idAgregado() != null
                ? comando.idAgregado().toString()
                : contratoComIdentidade ? comando.osId().toString() : Long.toString(comando.ordemServicoId());
        long sequencia = outboxRepository.proximaSequencia(tipoAgregado, idAgregado);
        long versaoAgregado = contratoComIdentidade && comando.versaoAgregado() != null
                ? comando.versaoAgregado() : sequencia;
        LocalDateTime agora = LocalDateTime.now(clock);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("naturezaMensagem", "command");
        envelope.put("tipoMensagem", comando.tipoMensagem());
        envelope.put("versaoEsquema", 1);
        envelope.put(contratoComIdentidade ? "idMensagem" : "mensagemId", mensagemId.toString());
        envelope.put("servicoOrigem", SERVICO_ORIGEM);
        envelope.put("ordemServicoId", contratoComIdentidade ? comando.osId().toString() : idAgregado);
        if (contratoComIdentidade) envelope.put("filialId", comando.filialId().toString());
        envelope.put("correlationId", correlationId.toString());
        envelope.put("idCausadora", idCausadora.toString());
        envelope.put(contratoComIdentidade ? "idSaga" : "sagaId", comando.sagaId().toString());
        envelope.put("chaveIdempotencia", comando.chaveIdempotencia());
        envelope.put("tipoAgregado", tipoAgregado);
        envelope.put("idAgregado", idAgregado);
        envelope.put("versaoAgregado", versaoAgregado);
        if (contratoComIdentidade && "execution.commitment.prepare.v1".equals(comando.tipoMensagem())) {
            envelope.put("idCompromisso", idAgregado);
            envelope.put("revisaoCompromisso", versaoAgregado);
        }
        envelope.put("sequenciaPublicacao", sequencia);
        envelope.put("ocorridoEm", agora.atOffset(ZoneOffset.UTC).toString());
        envelope.put(contratoComIdentidade ? "dados" : "payload", comando.payload());

        OutboxEntity mensagem = new OutboxEntity();
        mensagem.setMensagemId(mensagemId);
        mensagem.setDestinoFila(comando.destino());
        mensagem.setNaturezaMensagem("command");
        mensagem.setTipoMensagem(comando.tipoMensagem());
        mensagem.setCorrelationId(correlationId);
        mensagem.setIdCausadora(idCausadora);
        mensagem.setSagaId(comando.sagaId());
        mensagem.setTipoAgregado(tipoAgregado);
        mensagem.setIdAgregado(idAgregado);
        mensagem.setVersaoAgregado(versaoAgregado);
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
