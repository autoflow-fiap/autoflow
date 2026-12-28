package com.autoflow.application.gateway;

public interface BillingGateway {
    enum StatusPagamento {
        CONCLUIDO,
        ABERTO,
        PENDENTE,
        DESCONHECIDO,
        NAO_CRIADO
    }

    StatusPagamento consultarStatus(Long ordemServicoId);
}
