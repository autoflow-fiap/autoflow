package com.autoflow.infrastructure.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.UUID;

/** Envelope de um fato recebido em atendimento-events. Campos obrigatórios ausentes são erro permanente. */
public record EnvelopeFato(UUID mensagemId, String tipo, Long ordemServicoId, UUID sagaId, UUID correlationId,
                           String servicoOrigem, JsonNode payload) {

    public static EnvelopeFato ler(ObjectMapper objectMapper, String corpo) {
        JsonNode raiz;
        try {
            raiz = objectMapper.readTree(corpo);
        } catch (JsonProcessingException exception) {
            throw new MensagemInvalidaException("Mensagem não é um JSON válido", exception);
        }
        if (raiz == null || !raiz.isObject()) throw new MensagemInvalidaException("Envelope ausente ou inválido");
        try {
            return new EnvelopeFato(
                    UUID.fromString(obrigatorio(raiz, "mensagemId")),
                    obrigatorio(raiz, "tipoMensagem"),
                    Long.valueOf(obrigatorio(raiz, "ordemServicoId")),
                    opcionalUuid(raiz, "sagaId"),
                    opcionalUuid(raiz, "correlationId"),
                    obrigatorio(raiz, "servicoOrigem"),
                    raiz.path("payload"));
        } catch (IllegalArgumentException exception) {
            throw new MensagemInvalidaException("Envelope com campo inválido: " + exception.getMessage(), exception);
        }
    }

    private static String obrigatorio(JsonNode raiz, String campo) {
        String valor = raiz.path(campo).asText("");
        if (valor.isBlank()) throw new IllegalArgumentException("campo obrigatório ausente: " + campo);
        return valor;
    }

    private static UUID opcionalUuid(JsonNode raiz, String campo) {
        String valor = raiz.path(campo).asText("");
        return valor.isBlank() ? null : UUID.fromString(valor);
    }
}
