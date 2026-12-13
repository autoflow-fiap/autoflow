package com.autoflow.infrastructure.messaging;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AtendimentoEventConsumerTest {

    private final SqsClient sqs = mock(SqsClient.class);
    private final ProcessadorFatosAtendimento processador = mock(ProcessadorFatosAtendimento.class);
    private final AtendimentoEventConsumer consumer =
            new AtendimentoEventConsumer(sqs, processador, "http://fila/atendimento-events", true);
    private final Message mensagem = Message.builder().messageId("m1").body("corpo").receiptHandle("rh").build();

    @Test
    void consumerDesabilitadoNaoConsultaFila() {
        var consumerDesabilitado =
                new AtendimentoEventConsumer(sqs, processador, "http://fila/atendimento-events", false);

        consumerDesabilitado.consumePending();

        verifyNoInteractions(sqs);
    }

    @Test
    void consumerSemUrlNaoConsultaFila() {
        var consumerSemUrl =
                new AtendimentoEventConsumer(sqs, processador, " ", true);

        consumerSemUrl.consumePending();

        verifyNoInteractions(sqs);
    }

    @Test
    void consumePendingRecebeMensagensEConfirmaCadaUmaProcessada() {
        var segundaMensagem = Message.builder()
                .messageId("m2")
                .body("corpo-2")
                .receiptHandle("rh-2")
                .build();
        var requisicao = ReceiveMessageRequest.builder()
                .queueUrl("http://fila/atendimento-events")
                .maxNumberOfMessages(10)
                .waitTimeSeconds(20)
                .build();
        when(sqs.receiveMessage(requisicao))
                .thenReturn(ReceiveMessageResponse.builder()
                        .messages(mensagem, segundaMensagem)
                        .build());
        when(processador.processar("corpo"))
                .thenReturn(ProcessadorFatosAtendimento.Resultado.APLICADA);
        when(processador.processar("corpo-2"))
                .thenReturn(ProcessadorFatosAtendimento.Resultado.DUPLICADA);

        consumer.consumePending();

        verify(sqs).receiveMessage(requisicao);
        verify(processador).processar("corpo");
        verify(processador).processar("corpo-2");
        verify(sqs, times(2)).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void confirmaNoSqsSomenteDepoisDoCommitLocal() {
        when(processador.processar("corpo")).thenReturn(ProcessadorFatosAtendimento.Resultado.APLICADA);

        consumer.tratar(mensagem);

        InOrder ordem = inOrder(processador, sqs);
        ordem.verify(processador).processar("corpo");
        ordem.verify(sqs).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void duplicataJaProcessadaEConfirmadaSemReaplicarEfeitos() {
        when(processador.processar("corpo")).thenReturn(ProcessadorFatosAtendimento.Resultado.DUPLICADA);

        consumer.tratar(mensagem);

        verify(sqs).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void falhaTransitoriaNaoConfirmaAMensagem() {
        when(processador.processar(anyString())).thenThrow(new IllegalStateException("banco indisponivel"));

        consumer.tratar(mensagem);

        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    void mensagemPermanentementeInvalidaNaoEConfirmadaEVaiParaDlqPeloRedrive() {
        when(processador.processar(anyString())).thenThrow(new MensagemInvalidaException("schema incompativel"));

        consumer.tratar(mensagem);

        verify(sqs, never()).deleteMessage(any(DeleteMessageRequest.class));
    }
}
