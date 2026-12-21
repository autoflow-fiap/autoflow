package com.autoflow.application.usecases.ordemservico;

import com.autoflow.application.exception.ApplicationException;
import com.autoflow.application.gateway.OrdemServicoGateway;
import com.autoflow.application.gateway.BillingGateway;
import com.autoflow.application.port.in.ordemservico.EntregarOrdemServicoUseCase;
import com.autoflow.domain.ordemservico.OrdemServico;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.LocalDateTime;


public class EntregarOrdemServicoUseCaseImpl implements EntregarOrdemServicoUseCase {
    private final OrdemServicoGateway ordemServicoGateway;
    private final RegistrarHistoricoStatusOsService registrarHistoricoStatusOs;
    private final BillingGateway billingGateway;
    private final RegistrarEntregaOrdemServicoService registrarEntrega;
    private final Clock clock;

    public EntregarOrdemServicoUseCaseImpl(
            OrdemServicoGateway ordemServicoGateway,
            RegistrarHistoricoStatusOsService registrarHistoricoStatusOs,
            Clock clock) {
        this(ordemServicoGateway, registrarHistoricoStatusOs,
                ordemServicoId -> BillingGateway.StatusPagamento.DESCONHECIDO, clock);
    }

    /** Sem o serviço transacional injetado: uso em testes unitários (sem fronteira de transação). */
    public EntregarOrdemServicoUseCaseImpl(
            OrdemServicoGateway ordemServicoGateway,
            RegistrarHistoricoStatusOsService registrarHistoricoStatusOs,
            BillingGateway billingGateway,
            Clock clock) {
        this(ordemServicoGateway, registrarHistoricoStatusOs, billingGateway,
                new RegistrarEntregaOrdemServicoService(ordemServicoGateway, registrarHistoricoStatusOs, clock),
                clock);
    }

    @Autowired
    public EntregarOrdemServicoUseCaseImpl(
            OrdemServicoGateway ordemServicoGateway,
            RegistrarHistoricoStatusOsService registrarHistoricoStatusOs,
            BillingGateway billingGateway,
            RegistrarEntregaOrdemServicoService registrarEntrega,
            Clock clock) {
        this.ordemServicoGateway = ordemServicoGateway;
        this.registrarHistoricoStatusOs = registrarHistoricoStatusOs;
        this.billingGateway = billingGateway;
        this.registrarEntrega = registrarEntrega;
        this.clock = clock;
    }

    /**
     * A consulta financeira a Billing (REST) ocorre fora de transação, sem conexão de banco aberta.
     * Só a transferência física é registrada em transação curta ({@link RegistrarEntregaOrdemServicoService}).
     */
    @Override
    public OrdemServico execute(String numeroOs) {
        OrdemServico os = ordemServicoGateway.findByNumeroOs(numeroOs)
                .orElseThrow(() -> ApplicationException.notFound("Ordem de serviço não encontrada."));
        BillingGateway.StatusPagamento status =
                billingGateway.consultarStatus(os.getId());
        if (status != BillingGateway.StatusPagamento.CONCLUIDO) {
            throw ApplicationException.conflict(
                    "Entrega bloqueada: pagamento não confirmado autoritativamente.");
        }
        return registrarEntrega.registrar(os.getId());
    }

    @Override
    public OrdemServico executarRetiradaSemReparo(String numeroOs) {
        OrdemServico os = ordemServicoGateway.findByNumeroOs(numeroOs)
                .orElseThrow(() -> ApplicationException.notFound("Ordem de serviço não encontrada."));
        os.entregarSemReparo(LocalDateTime.now(clock));
        OrdemServico salva = ordemServicoGateway.save(os);
        registrarHistoricoStatusOs.registrar(salva);
        return salva;
    }
}
