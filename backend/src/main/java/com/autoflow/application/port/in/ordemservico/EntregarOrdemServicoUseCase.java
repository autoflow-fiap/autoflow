package com.autoflow.application.port.in.ordemservico;

import com.autoflow.domain.ordemservico.OrdemServico;

public interface EntregarOrdemServicoUseCase {
    OrdemServico execute(String numeroOs);
    default OrdemServico executarRetiradaSemReparo(String numeroOs) {
        throw new UnsupportedOperationException("Retirada sem reparo não implementada");
    }
}
