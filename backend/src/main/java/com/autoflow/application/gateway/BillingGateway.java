package com.autoflow.application.gateway;

public interface BillingGateway {
    enum StatusPagamento {
        SETTLED,
        OPEN,
        PENDING,
        UNKNOWN,
        NOT_CREATED
    }

    StatusPagamento consultarStatus(Long ordemServicoId);
}
