package com.autoflow.infrastructure.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;

class EnvelopeFatoTest {
    @Test
    void acceptsFase4EventFromItsOwningService() throws Exception {
        UUID osId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID messageId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID diagnosisId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("naturezaMensagem", "event");
        envelope.put("tipoMensagem", "execution.diagnosis.started.v1");
        envelope.put("versaoEsquema", 1);
        envelope.put("idMensagem", messageId.toString());
        envelope.put("servicoOrigem", "execution");
        envelope.put("ordemServicoId", osId.toString());
        envelope.put("filialId", branchId.toString());
        envelope.put("idSaga", sagaId.toString());
        envelope.put("correlationId", correlationId.toString());
        envelope.put("idCausadora", UUID.randomUUID().toString());
        envelope.put("tipoAgregado", "diagnosis");
        envelope.put("idAgregado", diagnosisId.toString());
        envelope.put("versaoAgregado", 1);
        envelope.put("sequenciaPublicacao", 1);
        envelope.put("ocorridoEm", Instant.parse("2026-12-21T12:00:00Z").toString());
        envelope.put("dados", Map.of("diagnosticoId", diagnosisId.toString()));

        EnvelopeFato parsed = EnvelopeFato.ler(new ObjectMapper(), new ObjectMapper().writeValueAsString(envelope));

        org.junit.jupiter.api.Assertions.assertEquals("execution.diagnosis.started.v1", parsed.tipo());
        org.junit.jupiter.api.Assertions.assertEquals("execution", parsed.servicoOrigem());
        org.junit.jupiter.api.Assertions.assertEquals(osId, parsed.osId());
    }

    @Test
    void rejectsFase4EventWhoseServiceOriginDoesNotOwnItsType() throws Exception {
        UUID messageId = UUID.randomUUID();
        UUID osId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID causeId = UUID.randomUUID();
        UUID quoteId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("naturezaMensagem", "event");
        envelope.put("tipoMensagem", "billing.quote.available.v1");
        envelope.put("versaoEsquema", 1);
        envelope.put("idMensagem", messageId.toString());
        envelope.put("servicoOrigem", "execution");
        envelope.put("ordemServicoId", osId.toString());
        envelope.put("filialId", branchId.toString());
        envelope.put("idSaga", sagaId.toString());
        envelope.put("correlationId", correlationId.toString());
        envelope.put("idCausadora", causeId.toString());
        envelope.put("tipoAgregado", "quote");
        envelope.put("idAgregado", quoteId.toString());
        envelope.put("versaoAgregado", 1);
        envelope.put("sequenciaPublicacao", 1);
        envelope.put("ocorridoEm", Instant.parse("2026-12-21T12:00:00Z").toString());
        envelope.put("dados", Map.of());

        assertThrows(MensagemInvalidaException.class,
                () -> EnvelopeFato.ler(new ObjectMapper(), new ObjectMapper().writeValueAsString(envelope)));
    }

    @Test
    void rejectsFase4EventWithoutKnownServiceOwner() throws Exception {
        UUID osId = UUID.randomUUID();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("naturezaMensagem", "event");
        envelope.put("tipoMensagem", "inventory.consumed.v1");
        envelope.put("versaoEsquema", 1);
        envelope.put("idMensagem", UUID.randomUUID().toString());
        envelope.put("servicoOrigem", "execution");
        envelope.put("ordemServicoId", osId.toString());
        envelope.put("filialId", UUID.randomUUID().toString());
        envelope.put("idSaga", UUID.randomUUID().toString());
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("idCausadora", UUID.randomUUID().toString());
        envelope.put("tipoAgregado", "inventory");
        envelope.put("idAgregado", UUID.randomUUID().toString());
        envelope.put("versaoAgregado", 1);
        envelope.put("sequenciaPublicacao", 1);
        envelope.put("ocorridoEm", Instant.parse("2026-12-21T12:00:00Z").toString());
        envelope.put("dados", Map.of());

        assertThrows(MensagemInvalidaException.class,
                () -> EnvelopeFato.ler(new ObjectMapper(), new ObjectMapper().writeValueAsString(envelope)));
    }

    @Test
    void rejectsQuoteAvailableWhenAggregateMetadataDoesNotMatchQuoteIdentity() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        UUID quoteId = UUID.randomUUID();
        ObjectNode envelope = mapper.createObjectNode();
        envelope.put("naturezaMensagem", "event");
        envelope.put("tipoMensagem", "billing.quote.available.v1");
        envelope.put("versaoEsquema", 1);
        envelope.put("idMensagem", UUID.randomUUID().toString());
        envelope.put("servicoOrigem", "billing");
        envelope.put("ordemServicoId", UUID.randomUUID().toString());
        envelope.put("filialId", UUID.randomUUID().toString());
        envelope.put("idSaga", UUID.randomUUID().toString());
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("idCausadora", UUID.randomUUID().toString());
        envelope.put("tipoAgregado", "quote");
        envelope.put("idAgregado", quoteId.toString());
        envelope.put("versaoAgregado", 1);
        envelope.put("sequenciaPublicacao", 1);
        envelope.put("ocorridoEm", Instant.parse("2026-12-21T12:00:00Z").toString());
        envelope.set("dados", mapper.createObjectNode().put("idOrcamento", quoteId.toString()));

        ObjectNode wrongType = envelope.deepCopy();
        wrongType.put("tipoAgregado", "order");
        ObjectNode wrongId = envelope.deepCopy();
        wrongId.put("idAgregado", UUID.randomUUID().toString());

        assertThrows(MensagemInvalidaException.class,
                () -> EnvelopeFato.ler(mapper, mapper.writeValueAsString(wrongType)));
        assertThrows(MensagemInvalidaException.class,
                () -> EnvelopeFato.ler(mapper, mapper.writeValueAsString(wrongId)));
    }
}
