package com.autoflow.presentation.ordemservico.acompanhamento.response;

import com.autoflow.application.output.ordemservico.acompanhamento.AcompanhamentoPublicoOutput;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import com.autoflow.domain.ordemservico.StatusOrdemServicoLegado;

import java.time.LocalDateTime;

public record AcompanhamentoPublicoResponse(
        String numeroOs,
        StatusOrdemServicoLegado status,
        LocalDateTime dataAbertura,
        LocalDateTime execucaoIniciadaEm,
        LocalDateTime finalizadaEm,
        LocalDateTime entregueEm,
        Long orcamentoId
) {

    public static AcompanhamentoPublicoResponse from(
            AcompanhamentoPublicoOutput resultado
    ) {
        return new AcompanhamentoPublicoResponse(
                resultado.numeroOs(),
                resultado.status().projetarLegado(),
                resultado.dataAbertura(),
                resultado.execucaoIniciadaEm(),
                resultado.finalizadaEm(),
                resultado.entregueEm(),
                resultado.orcamentoId()
        );
    }
}
