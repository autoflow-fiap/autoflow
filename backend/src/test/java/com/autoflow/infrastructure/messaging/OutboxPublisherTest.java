package com.autoflow.infrastructure.messaging;

import com.autoflow.infrastructure.persistence.entity.integration.OutboxEntity;
import com.autoflow.infrastructure.persistence.repository.OutboxRepository;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class OutboxPublisherTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-18T18:30:00Z"), ZoneOffset.UTC);

    private final OutboxRepository repository = mock(OutboxRepository.class);
    private final SqsClient sqs = mock(SqsClient.class);

    @Test
    void marcaComoEnviadaSomenteAposConfirmacaoDoBroker() {
        OutboxEntity mensagem = mensagem("execution-commands");
        when(repository.reivindicarPendentes(any(), anyInt())).thenReturn(List.of(mensagem));

        publicador(true, 3).publishPendente();

        verify(sqs).sendMessage(any(SendMessageRequest.class));
        assertNotNull(mensagem.getEnviadoEm());
        assertNull(mensagem.getUltimoErro());
    }

    @Test
    void falhaDoBrokerPersisteTentativaErroEBackoffSemMarcarComoEnviada() {
        OutboxEntity mensagem = mensagem("execution-commands");
        when(repository.reivindicarPendentes(any(), anyInt())).thenReturn(List.of(mensagem));
        when(sqs.sendMessage(any(SendMessageRequest.class))).thenThrow(new IllegalStateException("broker fora"));

        publicador(true, 3).publishPendente();

        assertNull(mensagem.getEnviadoEm());
        assertEquals(1, mensagem.getQuantidadeTentativasEnvio());
        assertTrue(mensagem.getUltimoErro().contains("broker fora"));
        assertTrue(mensagem.getProximoEnvioEm().isAfter(LocalDateTime.now(CLOCK)));
        assertNull(mensagem.getQuarentenaEm());
    }

    @Test
    void aoEsgotarTentativasVaiParaQuarentenaSemDescarteSilencioso() {
        OutboxEntity mensagem = mensagem("execution-commands");
        mensagem.setQuantidadeTentativasEnvio(2);
        when(repository.reivindicarPendentes(any(), anyInt())).thenReturn(List.of(mensagem));
        when(sqs.sendMessage(any(SendMessageRequest.class))).thenThrow(new IllegalStateException("broker fora"));

        publicador(true, 3).publishPendente();

        assertNotNull(mensagem.getQuarentenaEm());
        assertNull(mensagem.getEnviadoEm());
    }

    @Test
    void destinoSemUrlConfiguradaNaoEnviaERegistraErro() {
        OutboxEntity mensagem = mensagem("billing-commands");
        when(repository.reivindicarPendentes(any(), anyInt())).thenReturn(List.of(mensagem));

        publicador(true, 3).publishPendente();

        verifyNoInteractions(sqs);
        assertTrue(mensagem.getUltimoErro().contains("billing-commands"));
        assertEquals(1, mensagem.getQuantidadeTentativasEnvio());
    }

    @Test
    void desabilitadoNaoReivindicaNada() {
        publicador(false, 3).publishPendente();

        verifyNoInteractions(repository, sqs);
    }

    private OutboxPublisher publicador(boolean habilitado, int maxTentativas) {
        return new OutboxPublisher(repository, sqs, CLOCK, "http://fila/execution-commands", "",
                "http://fila/atendimento-events", "", habilitado, 50, maxTentativas, 5);
    }

    private OutboxEntity mensagem(String destino) {
        OutboxEntity m = new OutboxEntity();
        m.setMensagemId(UUID.randomUUID());
        m.setDestinoFila(destino);
        m.setTipoMensagem("execution.diagnosis.start.v1");
        m.setPayloadJson("{}");
        m.setCriadoEm(LocalDateTime.now(CLOCK));
        return m;
    }
}
