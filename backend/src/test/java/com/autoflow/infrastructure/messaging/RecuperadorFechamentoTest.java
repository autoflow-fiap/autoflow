package com.autoflow.infrastructure.messaging;

import com.autoflow.infrastructure.messaging.enums.DestinoSagaEnum;
import com.autoflow.infrastructure.messaging.enums.StatusSagaEnum;
import com.autoflow.infrastructure.persistence.entity.saga.SagaCheckpointEntity;
import com.autoflow.infrastructure.persistence.repository.SagaCheckpointRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.autoflow.infrastructure.messaging.SagaConstantes.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecuperadorFechamentoTest {

    private static final Clock CLOCK =
            Clock.fixed(Instant.parse("2026-08-18T18:30:00Z"), ZoneOffset.UTC);

    private final SagaCheckpointRepository checkpointRepository =
            mock(SagaCheckpointRepository.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private RecuperadorFechamento reconciliador;

    @BeforeEach
    void preparar() {
        reconciliador = new RecuperadorFechamento(
                checkpointRepository, outboxWriter, objectMapper, CLOCK);
        ReflectionTestUtils.setField(reconciliador, "enabled", true);
        ReflectionTestUtils.setField(reconciliador, "idadeMinimaSegundos", 30L);
    }

    @Test
    void reconciliarQuandoDesabilitadoNaoConsultaCheckpoints() {
        ReflectionTestUtils.setField(reconciliador, "enabled", false);

        reconciliador.reconciliar();

        verifyNoInteractions(checkpointRepository);
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void reconciliarSemCheckpointsAdiadosNaoEnviaComando() {
        LocalDateTime limiteEsperado =
                LocalDateTime.now(CLOCK).minusSeconds(30);
        when(checkpointRepository.findByTipoSagaAndStatusAndAtualizadoEmBefore(
                TIPO_FECHAMENTO_OS, StatusSagaEnum.ADIADO.getValor(), limiteEsperado))
                .thenReturn(List.of());

        reconciliador.reconciliar();

        verifyNoInteractions(outboxWriter);
    }

    @Test
    void reconciliarReenviaComandoComMesmoClosureIdEAtualizaCheckpoint() {
        SagaCheckpointEntity checkpoint = checkpointValido();
        LocalDateTime limiteEsperado =
                LocalDateTime.now(CLOCK).minusSeconds(30);
        when(checkpointRepository.findByTipoSagaAndStatusAndAtualizadoEmBefore(
                TIPO_FECHAMENTO_OS, StatusSagaEnum.ADIADO.getValor(), limiteEsperado))
                .thenReturn(List.of(checkpoint));

        reconciliador.reconciliar();

        ArgumentCaptor<OutboxWriter.Comando> captor =
                ArgumentCaptor.forClass(OutboxWriter.Comando.class);
        verify(outboxWriter).enfileirar(captor.capture());
        OutboxWriter.Comando comando = captor.getValue();
        assertEquals(DestinoSagaEnum.BILLING_COMMANDS.getFila(), comando.destino());
        assertEquals("billing.closure.freeze.v1", comando.tipoMensagem());
        assertEquals(checkpoint.getOrdemServicoId(), comando.ordemServicoId());
        assertEquals(checkpoint.getSagaId(), comando.sagaId());
        assertEquals("fechamento-" + checkpoint.getFechamentoId(),
                comando.chaveIdempotencia());
        assertNotNull(comando.payload());

        assertEquals(StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), checkpoint.getStatus());
        assertEquals("FECHAMENTO_REENVIADO", checkpoint.getStep());
        assertEquals(4L, checkpoint.getVersaoAgregado());
        assertEquals(LocalDateTime.now(CLOCK), checkpoint.getAtualizadoEm());
        verify(checkpointRepository).save(checkpoint);
    }

    @Test
    void reconciliarNaoReenviaCheckpointSemComando() {
        SagaCheckpointEntity checkpoint = checkpointValido();
        checkpoint.setPayloadJson("{\"outroCampo\":{}}");
        when(checkpointRepository.findByTipoSagaAndStatusAndAtualizadoEmBefore(
                anyString(), anyString(), any(LocalDateTime.class)))
                .thenReturn(List.of(checkpoint));

        reconciliador.reconciliar();

        verifyNoInteractions(outboxWriter);
        verify(checkpointRepository, never()).save(checkpoint);
    }

    @Test
    void reconciliarNaoReenviaCheckpointSemClosureId() {
        SagaCheckpointEntity checkpoint = checkpointValido();
        checkpoint.setFechamentoId(null);
        when(checkpointRepository.findByTipoSagaAndStatusAndAtualizadoEmBefore(
                anyString(), anyString(), any(LocalDateTime.class)))
                .thenReturn(List.of(checkpoint));

        reconciliador.reconciliar();

        verifyNoInteractions(outboxWriter);
        verify(checkpointRepository, never()).save(checkpoint);
    }

    @Test
    void reconciliarIgnoraCheckpointComJsonInvalido() {
        SagaCheckpointEntity checkpoint = checkpointValido();
        checkpoint.setPayloadJson("{");
        when(checkpointRepository.findByTipoSagaAndStatusAndAtualizadoEmBefore(
                anyString(), anyString(), any(LocalDateTime.class)))
                .thenReturn(List.of(checkpoint));

        reconciliador.reconciliar();

        verifyNoInteractions(outboxWriter);
        verify(checkpointRepository, never()).save(checkpoint);
    }

    private SagaCheckpointEntity checkpointValido() {
        SagaCheckpointEntity checkpoint = new SagaCheckpointEntity();
        checkpoint.setSagaId(UUID.randomUUID());
        checkpoint.setOrdemServicoId(10L);
        checkpoint.setTipoSaga(TIPO_FECHAMENTO_OS);
        checkpoint.setStatus(StatusSagaEnum.ADIADO.getValor());
        checkpoint.setStep("RECONCILIAR");
        checkpoint.setVersaoAgregado(3L);
        checkpoint.setFechamentoId(UUID.randomUUID());
        checkpoint.setPayloadJson(
                "{\"comandoFechamento\":{\"closureId\":\""
                        + checkpoint.getFechamentoId()
                        + "\",\"compromissos\":[],\"adicionais\":[]}}");
        checkpoint.setAtualizadoEm(LocalDateTime.now(CLOCK).minusMinutes(1));
        return checkpoint;
    }
}
