package com.autoflow.infrastructure.messaging.enums;


public enum DestinoSagaEnum {

    EXECUTION_COMMANDS("execution-commands"),
    BILLING_COMMANDS("billing-commands");

    private final String fila;

    DestinoSagaEnum(String fila) {
        this.fila = fila;
    }

    public String getFila() {
        return fila;
    }

}

