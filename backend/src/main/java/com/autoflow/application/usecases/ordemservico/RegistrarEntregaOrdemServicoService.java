package com.autoflow.application.usecases.ordemservico;

import com.autoflow.application.exception.ApplicationException;
import com.autoflow.application.gateway.OrdemServicoGateway;
import com.autoflow.application.transaction.TransactionalUseCase;
import com.autoflow.domain.ordemservico.OrdemServico;
import lombok.RequiredArgsConstructor;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * Registra a transferência física em transação curta, sem chamada de rede aberta.
 * A consulta financeira a Billing acontece antes, fora desta transação.
 */
@RequiredArgsConstructor
public class RegistrarEntregaOrdemServicoService {

    private final OrdemServicoGateway ordemServicoGateway;
    private final RegistrarHistoricoStatusOsService registrarHistoricoStatusOs;
    private final Clock clock;

    @TransactionalUseCase
    public OrdemServico registrar(Long ordemServicoId) {
        OrdemServico os = ordemServicoGateway.findByIdForUpdate(ordemServicoId)
                .orElseThrow(() -> ApplicationException.notFound("Ordem de serviço não encontrada."));
        os.entregar(LocalDateTime.now(clock));
        OrdemServico salva = ordemServicoGateway.save(os);
        registrarHistoricoStatusOs.registrar(salva);
        return salva;
    }
}
