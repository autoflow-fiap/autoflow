package com.autoflow.presentation.ordemservico.acompanhamento;

import com.autoflow.application.output.ordemservico.acompanhamento.*;
import com.autoflow.presentation.ordemservico.acompanhamento.response.AcompanhamentoOrdemServicoResponse;
import com.autoflow.presentation.ordemservico.acompanhamento.response.HistoricoStatusOsResponse;
import com.autoflow.presentation.ordemservico.acompanhamento.response.OrcamentoResumoResponse;
import com.autoflow.presentation.ordemservico.response.ItemNecessarioResponse;
import com.autoflow.presentation.ordemservico.response.ServicoOsResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import java.util.List;

@Mapper(componentModel = "spring")
public interface AcompanhamentoControllerMapper {

    List<AcompanhamentoOrdemServicoResponse> toResponse(List<AcompanhamentoOrdemServicoOutput> output);

    @Mapping(target = "statusAtual", expression = "java(output.statusAtual().projetarLegado())")
    AcompanhamentoOrdemServicoResponse toResponse(AcompanhamentoOrdemServicoOutput output);

    OrcamentoResumoResponse toResponse(OrcamentoResumoOutput output);

    @Mapping(target = "status", expression = "java(output.status().projetarLegado())")
    HistoricoStatusOsResponse toResponse(HistoricoStatusOsOutput output);

    ItemNecessarioResponse toResponse(ItemNecessarioOutput output);

    ServicoOsResponse toResponse(ServicoSolicitadoOutput output);
}
