package com.autoflow.infrastructure.messaging;

/** Tipos, status e destinos dos checkpoints de Saga de Atendimento (separados do estado global da OS). */
public final class SagaConstantes {
    private SagaConstantes() {
    }

    public static final String TIPO_PUBLICACAO_ORCAMENTO = "PUBLICACAO_ORCAMENTO";
    public static final String TIPO_EXECUCAO_COMPROMISSO = "EXECUCAO_COMPROMISSO";
    public static final String TIPO_ADICIONAL = "ADICIONAL";
    public static final String TIPO_FECHAMENTO_OS = "FECHAMENTO_OS";
}
