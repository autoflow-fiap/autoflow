package com.autoflow.domain.ordemservico;

public enum StatusOrdemServico {
    RECEBIDA,
    EM_DIAGNOSTICO,
    AGUARDANDO_ORCAMENTO,
    AGUARDANDO_APROVACAO,
    AGUARDANDO_EXECUCAO,
    EM_EXECUCAO,
    FINALIZADA,
    ENTREGUE,
    ENCERRADA_SEM_REPARO,
    ENTREGUE_SEM_REPARO;

    public StatusOrdemServicoLegado projetarLegado() {
        return switch (this) {
            case AGUARDANDO_ORCAMENTO, AGUARDANDO_APROVACAO -> StatusOrdemServicoLegado.AGUARDANDO_APROVACAO;
            case AGUARDANDO_EXECUCAO, EM_EXECUCAO -> StatusOrdemServicoLegado.EM_EXECUCAO;
            case ENCERRADA_SEM_REPARO, ENTREGUE_SEM_REPARO, FINALIZADA, ENTREGUE
                    -> this == ENTREGUE || this == ENTREGUE_SEM_REPARO
                    ? StatusOrdemServicoLegado.ENTREGUE
                    : StatusOrdemServicoLegado.FINALIZADA;
            default -> StatusOrdemServicoLegado.valueOf(name());
        };
    }
}