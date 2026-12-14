package com.autoflow.presentation.ordemservico.response;

import com.autoflow.domain.orcamento.Orcamento;
import com.autoflow.domain.ordemservico.OrdemServico;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import com.autoflow.domain.ordemservico.StatusOrdemServicoLegado;
import com.autoflow.presentation.ordemservico.acompanhamento.response.OrcamentoResumoResponse;

import java.time.LocalDateTime;
import java.util.List;

public record OrdemServicoDetalheResponse(
        Long id,
        String numeroOs,
        StatusOrdemServicoLegado status,
        LocalDateTime dataAbertura,
        LocalDateTime ultimaAtualizacao,
        LocalDateTime execucaoIniciadaEm,
        LocalDateTime finalizadaEm,
        LocalDateTime entregueEm,
        ClienteOrdemServicoResponse cliente,
        VeiculoOrdemServicoResponse veiculo,
        List<ServicoOsResponse> servicos,
        OrcamentoResumoResponse orcamentoAtual,
        DiagnosticoDetalheResponse diagnostico
) {
    public static OrdemServicoDetalheResponse fromDomain(
            OrdemServico os,
            Orcamento orcamentoAtual
    ) {
        return new OrdemServicoDetalheResponse(
                os.getId(),
                os.getNumeroOs(),
                os.getStatus().projetarLegado(),
                os.getDataAbertura(),
                os.getUltimaAtualizacao(),
                os.getExecucaoIniciadaEm(),
                os.getFinalizadaEm(),
                os.getEntregueEm(),
                ClienteOrdemServicoResponse.fromDomain(os),
                VeiculoOrdemServicoResponse.fromDomain(os),
                os.getServicosSolicitados().stream()
                        .map(ServicoOsResponse::fromDomain)
                        .toList(),
                orcamentoAtual == null ? null : OrcamentoResumoResponse.from(orcamentoAtual),
                DiagnosticoDetalheResponse.fromDomain(os.getDiagnostico())
        );
    }
}
