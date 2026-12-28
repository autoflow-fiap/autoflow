package com.autoflow.infrastructure.messaging;

/**
 * Mensagem permanentemente incompatível (schema, conflito de identidade, fato sem destino).
 * Nunca é confirmada no SQS: após o limite de recebimentos segue para a DLQ.
 */
public class MensagemInvalidaException extends RuntimeException {
    public MensagemInvalidaException(String message) {
        super(message);
    }

    public MensagemInvalidaException(String message, Throwable cause) {
        super(message, cause);
    }
}
