package com.autoflow.application.gateway;

import java.util.List;

public interface AtendimentoSagaGateway {
    void iniciarSagaDeDiagnostico(Long ordemServicoId, List<Long> servicoIds);
}
