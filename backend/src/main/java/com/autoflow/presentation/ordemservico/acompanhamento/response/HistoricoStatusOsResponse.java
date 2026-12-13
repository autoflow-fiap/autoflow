package com.autoflow.presentation.ordemservico.acompanhamento.response;

import com.autoflow.domain.ordemservico.HistoricoStatusOs;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import com.autoflow.domain.ordemservico.StatusOrdemServicoLegado;

import java.time.LocalDateTime;

public record HistoricoStatusOsResponse(
        StatusOrdemServicoLegado status,
        String mensagemCliente,
        LocalDateTime registradoEm
) {
    public static HistoricoStatusOsResponse from(HistoricoStatusOs historico) {
        return new HistoricoStatusOsResponse(
                historico.getStatus().projetarLegado(),
                historico.getMensagemCliente(),
                historico.getRegistradoEm()
        );
    }
}
