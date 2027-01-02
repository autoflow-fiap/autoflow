package com.autoflow.infrastructure.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.UUID;
import java.time.Instant;

/** Leitor de envelope F4; as aliases antigas permanecem para consumidores F3 durante a transição. */
public record EnvelopeFato(UUID mensagemId, String tipo, Long ordemServicoId, UUID osId, UUID filialId,
                           UUID sagaId, UUID correlationId, String servicoOrigem, JsonNode payload) {

    public static EnvelopeFato ler(ObjectMapper objectMapper, String corpo) {
        JsonNode raiz;
        try {
            raiz = objectMapper.readTree(corpo);
        } catch (JsonProcessingException exception) {
            throw new MensagemInvalidaException("Mensagem não é um JSON válido", exception);
        }
        if (raiz == null || !raiz.isObject()) throw new MensagemInvalidaException("Envelope ausente ou inválido");
        try {
            String ordem = obrigatorio(raiz, "ordemServicoId");
            Long idInterno = null;
            UUID idExterno = null;
            try {
                idInterno = Long.valueOf(ordem);
            } catch (NumberFormatException ignored) {
                idExterno = UUID.fromString(ordem);
            }
            String mensagem = valor(raiz, "idMensagem", "mensagemId");
            String saga = valor(raiz, "idSaga", "sagaId");
            JsonNode dados = raiz.has("dados") ? raiz.path("dados") : raiz.path("payload");
            if (!dados.isObject()) {
                if (raiz.has("idMensagem")) throw new IllegalArgumentException("dados obrigatório");
                dados = objectMapper.createObjectNode();
            }
            String tipo = obrigatorio(raiz, "tipoMensagem");
            String origem = obrigatorio(raiz, "servicoOrigem");
            if (raiz.has("idMensagem")) validarEnvelopeComIdentidade(raiz, mensagem, ordem, saga, tipo, origem);
            return new EnvelopeFato(UUID.fromString(mensagem), obrigatorio(raiz, "tipoMensagem"), idInterno,
                    idExterno, opcionalUuid(raiz, "filialId"), saga.isBlank() ? null : UUID.fromString(saga),
                    opcionalUuid(raiz, "correlationId"), origem, dados);
        } catch (IllegalArgumentException exception) {
            throw new MensagemInvalidaException("Envelope com campo inválido: " + exception.getMessage(), exception);
        }
    }

    private static void validarEnvelopeComIdentidade(JsonNode raiz, String mensagem, String ordem, String saga,
                                             String tipo, String origem) {
        String origemEsperada = tipo.startsWith("billing.") ? "billing"
                : tipo.startsWith("execution.") ? "execution" : null;
        if (origemEsperada == null || !origemEsperada.equals(origem)) {
            throw new IllegalArgumentException("servicoOrigem incompatível com tipoMensagem");
        }
        if (!"event".equals(obrigatorio(raiz, "naturezaMensagem"))
                || raiz.path("versaoEsquema").asInt(0) != 1) {
            throw new IllegalArgumentException("naturezaMensagem/versaoEsquema incompatível com evento F4");
        }
        UUID.fromString(mensagem);
        UUID.fromString(ordem);
        UUID.fromString(obrigatorio(raiz, "filialId"));
        UUID.fromString(saga);
        UUID.fromString(obrigatorio(raiz, "correlationId"));
        UUID.fromString(obrigatorio(raiz, "idCausadora"));
        String idAgregado = obrigatorio(raiz, "idAgregado");
        String tipoAgregado = obrigatorio(raiz, "tipoAgregado");
        if ("billing.quote.available.v1".equals(tipo)) {
            String idOrcamento = obrigatorio(raiz.path("dados"), "idOrcamento");
            if (!"quote".equals(tipoAgregado) || !idAgregado.equals(idOrcamento)) {
                throw new IllegalArgumentException("Agregado incompatível com billing.quote.available.v1");
            }
        }
        if (raiz.path("versaoAgregado").asLong(0) < 1
                || raiz.path("sequenciaPublicacao").asLong(0) < 1) {
            throw new IllegalArgumentException("versaoAgregado/sequenciaPublicacao devem ser positivas");
        }
        try {
            Instant.parse(obrigatorio(raiz, "ocorridoEm"));
        } catch (java.time.format.DateTimeParseException exception) {
            throw new IllegalArgumentException("ocorridoEm inválido");
        }
    }

    private static String valor(JsonNode raiz, String atual, String legado) {
        String valor = raiz.path(atual).asText("");
        return valor.isBlank() ? raiz.path(legado).asText("") : valor;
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
