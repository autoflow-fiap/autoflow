package com.autoflow.application.gateway;

import java.util.List;
import java.util.UUID;

public interface AtendimentoSagaGateway {
    void iniciarSagaDeDiagnostico(Long ordemServicoId, List<Long> servicoIds, UUID filialId);
}
