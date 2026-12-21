package com.autoflow.application.usecases.ordemservico;

import com.autoflow.application.exception.ApplicationException;
import com.autoflow.application.gateway.OrdemServicoGateway;
import com.autoflow.application.gateway.BillingGateway;
import com.autoflow.domain.ordemservico.OrdemServico;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EntregarOrdemServicoUseCaseTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-18T15:30:00Z"), ZoneOffset.UTC);

    @Mock
    private OrdemServicoGateway ordemServicoGateway;

    @Mock
    private RegistrarHistoricoStatusOsService registrarHistoricoStatusOs;

    @Mock
    private BillingGateway billingGateway;

    @Test
    void deveEntregarOsERegistrarHistorico() {
        var os = ordemFinalizada();
        when(ordemServicoGateway.findByNumeroOs("OS-1")).thenReturn(Optional.of(os));
        when(ordemServicoGateway.findByIdForUpdate(1L)).thenReturn(Optional.of(os));
        when(ordemServicoGateway.save(os)).thenReturn(os);
        when(billingGateway.consultarStatus(1L))
                .thenReturn(BillingGateway.StatusPagamento.CONCLUIDO);

        var resultado = new EntregarOrdemServicoUseCaseImpl(
                        ordemServicoGateway, registrarHistoricoStatusOs, billingGateway, CLOCK)
                .execute("OS-1");

        assertEquals(StatusOrdemServico.ENTREGUE, resultado.getStatus());
        verify(registrarHistoricoStatusOs).registrar(os);
    }

    @Test
    void deveRetornar404QuandoOsNaoExiste() {
        when(ordemServicoGateway.findByNumeroOs("OS-1")).thenReturn(Optional.empty());
        var useCase = new EntregarOrdemServicoUseCaseImpl(
                ordemServicoGateway, registrarHistoricoStatusOs, billingGateway, CLOCK);

        var exception = assertThrows(ApplicationException.class,
                () -> useCase.execute("OS-1"));

        assertEquals(ApplicationException.ErrorType.NOT_FOUND, exception.type());
    }

    @Test
    void deveRejeitarEntregaForaDoStatusFinalizado() {
        var os = ordemFinalizada();
        os.setStatus(StatusOrdemServico.EM_EXECUCAO);
        when(ordemServicoGateway.findByNumeroOs("OS-1")).thenReturn(Optional.of(os));
        when(ordemServicoGateway.findByIdForUpdate(1L)).thenReturn(Optional.of(os));
        when(billingGateway.consultarStatus(1L))
                .thenReturn(BillingGateway.StatusPagamento.CONCLUIDO);
        var useCase = new EntregarOrdemServicoUseCaseImpl(
                ordemServicoGateway, registrarHistoricoStatusOs, billingGateway, CLOCK);

        assertThrows(IllegalStateException.class,
                () -> useCase.execute("OS-1"));
    }

    @Test
    void deveRetirarSemReparoSemConsultarBilling() {
        var os = ordemFinalizada();
        os.setStatus(StatusOrdemServico.ENCERRADA_SEM_REPARO);
        when(ordemServicoGateway.findByNumeroOs("OS-1")).thenReturn(Optional.of(os));
        when(ordemServicoGateway.save(os)).thenReturn(os);

        var resultado = new EntregarOrdemServicoUseCaseImpl(
                        ordemServicoGateway, registrarHistoricoStatusOs, billingGateway, CLOCK)
                .executarRetiradaSemReparo("OS-1");

        assertEquals(StatusOrdemServico.ENTREGUE_SEM_REPARO, resultado.getStatus());
        verify(billingGateway, org.mockito.Mockito.never()).consultarStatus(org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void consultaAoBillingOcorreAntesEDelegaARegistroTransacionalSomenteQuandoCONCLUIDO() {
        var os = ordemFinalizada();
        when(ordemServicoGateway.findByNumeroOs("OS-1")).thenReturn(Optional.of(os));
        when(billingGateway.consultarStatus(1L)).thenReturn(BillingGateway.StatusPagamento.CONCLUIDO);
        var registrar = org.mockito.Mockito.mock(RegistrarEntregaOrdemServicoService.class);
        when(registrar.registrar(1L)).thenReturn(os);

        new EntregarOrdemServicoUseCaseImpl(ordemServicoGateway, registrarHistoricoStatusOs, billingGateway,
                registrar, CLOCK).execute("OS-1");

        var ordem = org.mockito.Mockito.inOrder(billingGateway, registrar);
        ordem.verify(billingGateway).consultarStatus(1L);
        ordem.verify(registrar).registrar(1L);
    }

    @Test
    void pagamentoNaoLiquidadoOuIndisponivelBloqueiaSemAbrirTransacaoDeEntrega() {
        var os = ordemFinalizada();
        when(ordemServicoGateway.findByNumeroOs("OS-1")).thenReturn(Optional.of(os));
        when(billingGateway.consultarStatus(1L)).thenReturn(BillingGateway.StatusPagamento.PENDENTE);
        var registrar = org.mockito.Mockito.mock(RegistrarEntregaOrdemServicoService.class);
        var useCase = new EntregarOrdemServicoUseCaseImpl(ordemServicoGateway, registrarHistoricoStatusOs,
                billingGateway, registrar, CLOCK);

        var bloqueada = assertThrows(ApplicationException.class, () -> useCase.execute("OS-1"));
        assertEquals(ApplicationException.ErrorType.CONFLICT, bloqueada.type());

        when(billingGateway.consultarStatus(1L))
                .thenThrow(ApplicationException.serviceUnavailable("Billing indisponivel"));
        var indisponivel = assertThrows(ApplicationException.class, () -> useCase.execute("OS-1"));
        assertEquals(ApplicationException.ErrorType.SERVICE_UNAVAILABLE, indisponivel.type());

        org.mockito.Mockito.verifyNoInteractions(registrar);
    }

    private OrdemServico ordemFinalizada() {
        var os = new OrdemServico();
        os.setId(1L);
        os.setNumeroOs("OS-1");
        os.setStatus(StatusOrdemServico.FINALIZADA);
        return os;
    }
}
