package com.autoflow.presentation.ordemservico.response;

import com.autoflow.application.output.ordemservico.StatusOrdemServicoOutput;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import com.autoflow.domain.ordemservico.StatusOrdemServicoLegado;

import java.time.LocalDateTime;

public record StatusOrdemServicoResponse(
        String numeroOs,
        StatusOrdemServicoLegado status,
        LocalDateTime ultimaAtualizacao
) {
    public static StatusOrdemServicoResponse from(StatusOrdemServicoOutput output) {
        return new StatusOrdemServicoResponse(
                output.numeroOs(),
                output.status().projetarLegado(),
                output.ultimaAtualizacao());
    }
}
