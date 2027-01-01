package com.autoflow.infrastructure.messaging;

import com.autoflow.infrastructure.persistence.entity.integration.OutboxEntity;
import com.autoflow.infrastructure.persistence.repository.OutboxRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class OutboxWriterTest {
    @Test
    void storesAggregateVersionSeparatelyFromPublicationSequence() throws Exception {
        OutboxRepository repository = mock(OutboxRepository.class);
        when(repository.proximaSequencia(eq("diagnosis"), anyString())).thenReturn(4L);
        OutboxWriter writer = new OutboxWriter(repository, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-12-21T12:00:00Z"), ZoneOffset.UTC));
        UUID osId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID sagaId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        UUID diagnosisId = UUID.randomUUID();
        var command = new OutboxWriter.Comando("execution-commands", "execution.diagnosis.start.v1",
                10L, sagaId, correlationId, null, "diagnosis-start-key", Map.of("diagnosticoId", diagnosisId),
                osId, branchId, "diagnosis", diagnosisId, 2L);

        writer.enfileirar(command);

        ArgumentCaptor<OutboxEntity> saved = ArgumentCaptor.forClass(OutboxEntity.class);
        verify(repository).save(saved.capture());
        assertEquals(2L, saved.getValue().getVersaoAgregado());
        assertEquals(4L, saved.getValue().getSequenciaPublicacao());
        var envelope = new ObjectMapper().readTree(saved.getValue().getPayloadJson());
        assertEquals(2L, envelope.path("versaoAgregado").asLong());
        assertEquals(4L, envelope.path("sequenciaPublicacao").asLong());
    }

    @Test
    void legacyCommandUsesPublicationSequenceAsAggregateVersion() throws Exception {
        OutboxRepository repository = mock(OutboxRepository.class);
        when(repository.proximaSequencia(eq(OutboxWriter.TIPO_AGREGADO), eq("10"))).thenReturn(6L);
        OutboxWriter writer = new OutboxWriter(repository, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-12-21T12:00:00Z"), ZoneOffset.UTC));
        UUID sagaId = UUID.randomUUID();
        UUID causeId = UUID.randomUUID();
        var command = new OutboxWriter.Comando("execution-commands", "execution.diagnosis.start.v1",
                10L, sagaId, null, causeId, "legacy-key", Map.of("diagnosticoId", "diagnosis-1"));

        writer.enfileirar(command);

        ArgumentCaptor<OutboxEntity> saved = ArgumentCaptor.forClass(OutboxEntity.class);
        verify(repository).save(saved.capture());
        assertEquals(6L, saved.getValue().getVersaoAgregado());
        assertEquals(6L, saved.getValue().getSequenciaPublicacao());
        var envelope = new ObjectMapper().readTree(saved.getValue().getPayloadJson());
        assertEquals(saved.getValue().getMensagemId().toString(), envelope.path("mensagemId").asText());
        assertEquals(causeId.toString(), envelope.path("idCausadora").asText());
        assertEquals("10", envelope.path("ordemServicoId").asText());
    }
}
