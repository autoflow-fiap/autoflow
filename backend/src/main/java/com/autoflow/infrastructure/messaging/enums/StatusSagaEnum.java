package com.autoflow.infrastructure.messaging.enums;

public enum StatusSagaEnum {

    AGUARDANDO_RESULTADO("WAITING_RESULT"),
    AGUARDANDO_DECISAO_HUMANA("WAITING_HUMAN_DECISION"),
    CONCLUIDA("COMPLETED"),
    APROVADO("APPROVED"),
    RECUSADO("REJECTED"),
    CONFIRMADO("CONFIRMED"),
    ADIADO("DEFERRED"),
    CONFLITO("CONFLICTED");

    private final String valor;

    StatusSagaEnum(String valor) {
        this.valor = valor;
    }

    public String getValor() {
        return valor;
    }
}
