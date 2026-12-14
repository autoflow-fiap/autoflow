package com.autoflow.infrastructure.messaging;

/** Tipos, status e destinos dos checkpoints de Saga de Atendimento (separados do estado global da OS). */
public final class SagaConstantes {
    private SagaConstantes() {
    }

    public static final String TIPO_PUBLICACAO_ORCAMENTO = "PUBLICACAO_ORCAMENTO";
    public static final String TIPO_EXECUCAO_COMPROMISSO = "EXECUCAO_COMPROMISSO";
    public static final String TIPO_ADICIONAL = "ADICIONAL";
    public static final String TIPO_FECHAMENTO_OS = "FECHAMENTO_OS";

    public static final String STATUS_AGUARDANDO_RESULTADO = "WAITING_RESULT";
    public static final String STATUS_AGUARDANDO_DECISAO_HUMANA = "WAITING_HUMAN_DECISION";
    public static final String STATUS_CONCLUIDA = "COMPLETED";
    public static final String STATUS_APROVADO = "APPROVED";
    public static final String STATUS_RECUSADO = "REJECTED";
    public static final String STATUS_CONFIRMADO = "CONFIRMED";
    public static final String STATUS_ADIADO = "DEFERRED";
    public static final String STATUS_CONFLITO = "CONFLICTED";

    public static final String DESTINO_EXECUTION_COMMANDS = "execution-commands";
    public static final String DESTINO_BILLING_COMMANDS = "billing-commands";
}
