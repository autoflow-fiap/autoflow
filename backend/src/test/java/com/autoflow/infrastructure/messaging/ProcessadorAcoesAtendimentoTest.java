package com.autoflow.infrastructure.messaging;

import com.autoflow.application.gateway.OrdemServicoGateway;
import com.autoflow.application.usecases.ordemservico.RegistrarHistoricoStatusOsService;
import com.autoflow.domain.ordemservico.OrdemServico;
import com.autoflow.domain.ordemservico.ServicoSolicitado;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import com.autoflow.domain.veiculo.Veiculo;
import com.autoflow.infrastructure.messaging.enums.DestinoSagaEnum;
import com.autoflow.infrastructure.messaging.enums.StatusSagaEnum;
import com.autoflow.infrastructure.persistence.entity.integration.InboxEntity;
import com.autoflow.infrastructure.persistence.entity.integration.OrdemServicoIdentityEntity;
import com.autoflow.infrastructure.persistence.entity.saga.SagaCheckpointEntity;
import com.autoflow.infrastructure.persistence.repository.InboxRepository;
import com.autoflow.infrastructure.persistence.repository.OrdemServicoIdentityRepository;
import com.autoflow.infrastructure.persistence.repository.SagaCheckpointRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.autoflow.infrastructure.messaging.ProcessadorAcoesAtendimento.Resultado;
import static com.autoflow.infrastructure.messaging.SagaConstantes.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ProcessadorAcoesAtendimentoTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-18T18:30:00Z"), ZoneOffset.UTC);

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<SagaCheckpointEntity> checkpoints = new ArrayList<>();
    private final List<InboxEntity> inbox = new ArrayList<>();
    private InboxRepository inboxRepository;
    private OrdemServicoIdentityRepository identityRepository;
    private SagaCheckpointRepository checkpointRepository;
    private OrdemServicoGateway ordemServicoGateway;
    private RegistrarHistoricoStatusOsService historico;
    private OutboxWriter outboxWriter;
    private ProcessadorAcoesAtendimento processador;
    private OrdemServico os;
    private UUID sagaPublicacao;

    @BeforeEach
    void preparar() {
        inboxRepository = mock(InboxRepository.class);
        identityRepository = mock(OrdemServicoIdentityRepository.class);
        checkpointRepository = mock(SagaCheckpointRepository.class);
        ordemServicoGateway = mock(OrdemServicoGateway.class);
        historico = mock(RegistrarHistoricoStatusOsService.class);
        outboxWriter = mock(OutboxWriter.class);

        when(inboxRepository.findByMensagemId(any())).thenAnswer(i -> inbox.stream()
                .filter(e -> e.getMensagemId().equals(i.getArgument(0))).findFirst());
        when(inboxRepository.save(any())).thenAnswer(i -> {
            inbox.add(i.getArgument(0));
            return i.getArgument(0);
        });
        when(checkpointRepository.save(any())).thenAnswer(i -> {
            SagaCheckpointEntity c = i.getArgument(0);
            if (!checkpoints.contains(c)) checkpoints.add(c);
            return c;
        });
        when(checkpointRepository.findBySagaId(any())).thenAnswer(i -> checkpoints.stream()
                .filter(c -> c.getSagaId().equals(i.getArgument(0))).findFirst());
        when(checkpointRepository.findByOrdemServicoIdAndTipoSaga(any(), any())).thenAnswer(i -> checkpoints.stream()
                .filter(c -> c.getOrdemServicoId().equals(i.getArgument(0))
                        && c.getTipoSaga().equals(i.getArgument(1))).toList());
        when(ordemServicoGateway.findByIdForUpdate(10L)).thenAnswer(i -> Optional.of(os));
        when(ordemServicoGateway.save(any())).thenAnswer(i -> i.getArgument(0));

        processador = new ProcessadorAcoesAtendimento(inboxRepository, identityRepository, checkpointRepository,
                ordemServicoGateway, historico, outboxWriter, mapper, CLOCK);

        os = OrdemServico.criar(1L, "Cliente", "123", "c@e.com", "11",
                new Veiculo(2L, "ABC1D23", "Honda", "Civic", 2020), "OS-1", LocalDateTime.now(CLOCK));
        os.setId(10L);
        os.adicionarServicosSolicitados(List.of(ServicoSolicitado.criar(5L, "Revisao", BigDecimal.TEN)));
        sagaPublicacao = UUID.randomUUID();
        checkpoints.add(checkpoint(sagaPublicacao, TIPO_PUBLICACAO_ORCAMENTO, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor()));
    }

    @Test
    void diagnosticoIniciadoAvancaOsERegistraHistoricoECheckpoint() {
        assertEquals(Resultado.APLICADA,
                processador.processar(fato("execution.diagnosis.started.v1", sagaPublicacao, Map.of())));

        assertEquals(StatusOrdemServico.EM_DIAGNOSTICO, os.getStatus());
        verify(historico).registrar(os);
        assertEquals("DIAGNOSTICO_INICIADO", checkpoints.get(0).getStep());
        assertEquals(1, inbox.size());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void diagnosticoConcluidoPublicaComandoDeOrcamentoParaBilling() {
        os.iniciarDiagnostico(LocalDateTime.now(CLOCK));

        processador.processar(fato("execution.diagnosis.completed.v1", sagaPublicacao, Map.of("laudo", "freio")));

        assertEquals(StatusOrdemServico.AGUARDANDO_ORCAMENTO, os.getStatus());
        var comando = comandoEnfileirado();
        assertEquals("billing.quote.publish.v1", comando.tipoMensagem());
        assertEquals(DestinoSagaEnum.BILLING_COMMANDS.getFila(), comando.destino());
        assertEquals(sagaPublicacao, comando.sagaId());
        assertEquals("orcamento-principal-10", comando.chaveIdempotencia());
        assertEquals(List.of(5L), comando.payload().get("servicoIds"));
    }

    @Test
    void fluxoFase4AvancaComIdentidadeERevisaoDeOrcamentoPersistidas() {
        UUID publicOsId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID diagnosisId = UUID.randomUUID();
        OrdemServicoIdentityEntity identity = new OrdemServicoIdentityEntity();
        identity.setOsId(publicOsId);
        identity.setOrdemServicoId(10L);
        identity.setFilialId(branchId);
        when(identityRepository.findByOsId(publicOsId)).thenReturn(Optional.of(identity));

        assertEquals(Resultado.APLICADA, processador.processar(fatoFase4("execution.diagnosis.started.v1",
                publicOsId, branchId, sagaPublicacao, "diagnosis", diagnosisId, 1, 1,
                Map.of("diagnosticoId", diagnosisId.toString(), "revisaoDiagnostico", 1))));
        assertEquals(StatusOrdemServico.EM_DIAGNOSTICO, os.getStatus());

        Map<String, Object> proposed = Map.of("itemCatalogoId", UUID.randomUUID().toString(),
                "descricaoCongelada", "Ignition repair", "quantidade", BigDecimal.ONE,
                "valorUnitarioReferencia", "428.00", "moeda", "BRL");
        assertEquals(Resultado.APLICADA, processador.processar(fatoFase4("execution.diagnosis.completed.v1",
                publicOsId, branchId, sagaPublicacao, "diagnosis", diagnosisId, 2, 2,
                Map.of("diagnosticoId", diagnosisId.toString(), "revisaoDiagnostico", 1,
                        "referenciaLaudo", diagnosisId.toString(), "constatacoes", "Ignition fault",
                        "trabalhoProposto", List.of(proposed), "concluidoEm", Instant.now(CLOCK).toString()))));
        assertEquals(StatusOrdemServico.AGUARDANDO_ORCAMENTO, os.getStatus());
        OutboxWriter.Comando quoteCommand = comandoEnfileirado();
        UUID quoteId = UUID.fromString(quoteCommand.payload().get("idOrcamento").toString());

        assertEquals(Resultado.APLICADA, processador.processar(fatoFase4("billing.quote.available.v1",
                publicOsId, branchId, sagaPublicacao, "quote", quoteId, 1, 1,
                Map.of("idOrcamento", quoteId.toString(), "revisaoOrcamento", 1, "tipo", "MAIN",
                        "total", "428.00", "moeda", "BRL"))));
        assertEquals(StatusOrdemServico.AGUARDANDO_APROVACAO, os.getStatus());
        assertEquals("AGUARDANDO_DECISAO_HUMANA", checkpoints.get(0).getStep());
        assertEquals(3, inbox.size());

        UUID commitmentId = UUID.randomUUID();
        assertEquals(Resultado.APLICADA, processador.processar(fatoFase4("billing.quote.decision-recorded.v1",
                publicOsId, branchId, sagaPublicacao, "quote", quoteId, 2, 2,
                Map.of("idDecisao", UUID.randomUUID().toString(), "idOrcamento", quoteId.toString(),
                        "revisaoOrcamento", 1, "decisao", "APPROVE", "idCompromisso", commitmentId.toString(),
                        "revisaoCompromisso", 1, "decididoEm", Instant.now(CLOCK).toString()))));
        assertEquals(StatusOrdemServico.AGUARDANDO_EXECUCAO, os.getStatus());
        ArgumentCaptor<OutboxWriter.Comando> captor = ArgumentCaptor.forClass(OutboxWriter.Comando.class);
        verify(outboxWriter, times(2)).enfileirar(captor.capture());
        OutboxWriter.Comando preparation = captor.getAllValues().get(1);
        assertEquals("execution.commitment.prepare.v1", preparation.tipoMensagem());
        assertEquals("commitment", preparation.tipoAgregado());
        assertEquals(commitmentId, preparation.idAgregado());
        assertEquals(1L, preparation.versaoAgregado());
        assertEquals(1, ((List<?>) preparation.payload().get("linhas")).size());

        UUID reservationId = UUID.fromString(preparation.payload().get("idReserva").toString());
        assertEquals(Resultado.APLICADA, processador.processar(fatoFase4(
                "execution.commitment.preparation-result.v1", publicOsId, branchId, preparation.sagaId(),
                "reservation", reservationId, 1, 1,
                Map.of("idReserva", reservationId.toString(), "idCompromisso", commitmentId.toString(),
                        "revisaoCompromisso", 1, "resultado", "PREPARED", "alocacoes", List.of(),
                        "confirmadoEm", Instant.now(CLOCK).toString()))));
        assertEquals("PREPARADO", checkpoints.get(1).getStep());
        assertEquals(Resultado.APLICADA, processador.processar(fatoFase4("execution.work.started.v1",
                publicOsId, branchId, preparation.sagaId(), "commitment", commitmentId, 2, 2,
                Map.of("idInicio", UUID.randomUUID().toString(), "idItemTrabalho",
                        ((Map<?, ?>) ((List<?>) preparation.payload().get("linhas")).get(0)).get("idItemTrabalho"),
                        "idCompromisso", commitmentId.toString(), "revisaoCompromisso", 1,
                        "iniciadoEm", Instant.now(CLOCK).toString(), "primeiroInicioFisico", true))));
        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());
    }

    @Test
    void aprovacaoFase4ComOrigemInvalidaFalhaAntesDeAlterarAOsOuASaga() {
        UUID publicOsId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        UUID quoteId = UUID.randomUUID();
        OrdemServicoIdentityEntity identity = new OrdemServicoIdentityEntity();
        identity.setOsId(publicOsId);
        identity.setOrdemServicoId(10L);
        identity.setFilialId(branchId);
        when(identityRepository.findByOsId(publicOsId)).thenReturn(Optional.of(identity));
        irPara(StatusOrdemServico.AGUARDANDO_APROVACAO);
        checkpoints.get(0).setPayloadJson("{\"orcamentoId\":\"" + quoteId + "\",\"versao\":1}");

        assertThrows(MensagemInvalidaException.class, () -> processador.processar(fatoFase4(
                "billing.quote.decision-recorded.v1", publicOsId, branchId, sagaPublicacao, "quote", quoteId,
                2, 2, Map.of("idOrcamento", quoteId.toString(), "revisaoOrcamento", 1,
                        "decisao", "APPROVE", "idCompromisso", "not-a-uuid", "revisaoCompromisso", 1))));

        assertEquals(StatusOrdemServico.AGUARDANDO_APROVACAO, os.getStatus());
        assertEquals("INICIAL", checkpoints.get(0).getStep());
        assertEquals(1, checkpoints.size());
        assertTrue(inbox.isEmpty());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void fatoFase4SemPayloadDeDadosEFalhaPermanenteAntesDeCarregarAOrdem() {
        irPara(StatusOrdemServico.AGUARDANDO_APROVACAO);

        assertThrows(MensagemInvalidaException.class, () -> processador.processar(fatoFase4SemDados(
                "billing.quote.decision-recorded.v1", UUID.randomUUID(), UUID.randomUUID(), sagaPublicacao,
                "quote", UUID.randomUUID(), 2, 2)));

        assertEquals(StatusOrdemServico.AGUARDANDO_APROVACAO, os.getStatus());
        assertTrue(inbox.isEmpty());
        verifyNoInteractions(identityRepository, ordemServicoGateway, outboxWriter);
    }

    @Test
    void eventoFase4DeOutraFilialNaoAlteraAOrdem() {
        UUID publicOsId = UUID.randomUUID();
        UUID branchId = UUID.randomUUID();
        OrdemServicoIdentityEntity identity = new OrdemServicoIdentityEntity();
        identity.setOsId(publicOsId);
        identity.setOrdemServicoId(10L);
        identity.setFilialId(UUID.randomUUID());
        when(identityRepository.findByOsId(publicOsId)).thenReturn(Optional.of(identity));

        assertThrows(MensagemInvalidaException.class, () -> processador.processar(fatoFase4(
                "execution.diagnosis.started.v1", publicOsId, branchId, sagaPublicacao,
                "diagnosis", UUID.randomUUID(), 1, 1, Map.of("diagnosticoId", UUID.randomUUID().toString()))));
        assertEquals(StatusOrdemServico.RECEBIDA, os.getStatus());
        assertTrue(inbox.isEmpty());
    }

    @Test
    void duplicataComMesmoIdEConteudoENoOpSemNovosEfeitos() {
        String corpo = fato("execution.diagnosis.started.v1", sagaPublicacao, Map.of());
        processador.processar(corpo);

        assertEquals(Resultado.DUPLICADA, processador.processar(corpo));

        verify(historico, times(1)).registrar(any());
        assertEquals(1, inbox.size());
    }

    @Test
    void osNaoEncontradaEFalhaPermanente() {
        when(ordemServicoGateway.findByIdForUpdate(10L)).thenReturn(Optional.empty());

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("execution.diagnosis.started.v1", sagaPublicacao, Map.of())));
    }

    @Test
    void reentregaDeDiagnosticoJaSuperadoNaoRegrideNemCriaHistorico() {
        processador.processar(fato("execution.diagnosis.started.v1", sagaPublicacao, Map.of()));

        processador.processar(fato(UUID.randomUUID(), "execution.diagnosis.started.v1", sagaPublicacao, Map.of()));

        assertEquals(StatusOrdemServico.EM_DIAGNOSTICO, os.getStatus());
        verify(historico, times(1)).registrar(any());
    }

    @ParameterizedTest
    @EnumSource(StatusOrdemServico.class)
    void rankCobreTodosOsEstadosDaOrdemServico(StatusOrdemServico status) {
        assertTrue(ProcessadorAcoesAtendimento.rank(status) >= 0);
    }

    @Test
    void mesmoIdComConteudoDiferenteEConflitoPermanente() {
        UUID id = UUID.randomUUID();
        processador.processar(fato(id, "execution.diagnosis.started.v1", sagaPublicacao, Map.of()));

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato(id, "execution.diagnosis.started.v1", sagaPublicacao, Map.of("x", 1))));
    }

    @Test
    void orcamentoDisponivelAntesDoDiagnosticoConcluidoEReentregueNaoDescartado() {
        os.iniciarDiagnostico(LocalDateTime.now(CLOCK));

        var erro = assertThrows(RuntimeException.class, () ->
                processador.processar(fato("billing.quote.available.v1", sagaPublicacao, Map.of())));

        assertFalse(erro instanceof MensagemInvalidaException);
        assertEquals(StatusOrdemServico.EM_DIAGNOSTICO, os.getStatus());
        assertTrue(inbox.isEmpty());
    }

    @Test
    void orcamentoDisponivelCriaCheckpointDeDecisaoHumana() {
        irPara(StatusOrdemServico.AGUARDANDO_ORCAMENTO);

        processador.processar(fato("billing.quote.available.v1", sagaPublicacao,
                Map.of("orcamentoId", 7, "versao", 1)));

        assertEquals(StatusOrdemServico.AGUARDANDO_APROVACAO, os.getStatus());
        assertEquals(StatusSagaEnum.AGUARDANDO_DECISAO_HUMANA.getValor(), checkpoints.get(0).getStatus());
        assertTrue(checkpoints.get(0).getPayloadJson().contains("orcamentoId"));
    }

    @Test
    void orcamentoDisponivelJaSuperadoNaoRegrideAOs() {
        irPara(StatusOrdemServico.AGUARDANDO_APROVACAO);

        processador.processar(fato(UUID.randomUUID(), "billing.quote.available.v1", sagaPublicacao,
                Map.of("orcamentoId", 7, "versao", 1)));

        assertEquals(StatusOrdemServico.AGUARDANDO_APROVACAO, os.getStatus());
    }

    @Test
    void aprovacaoDoOrcamentoPublicaPreparacaoDeExecucao() {
        irPara(StatusOrdemServico.AGUARDANDO_APROVACAO);

        processador.processar(fato("billing.quote.decision-recorded.v1", sagaPublicacao,
                Map.of("decisao", "APPROVE", "orcamentoId", 7, "versao", "1")));

        assertEquals(StatusOrdemServico.AGUARDANDO_EXECUCAO, os.getStatus());
        var comando = comandoEnfileirado();
        assertEquals("execution.commitment.prepare.v1", comando.tipoMensagem());
        assertEquals(DestinoSagaEnum.EXECUTION_COMMANDS.getFila(), comando.destino());
        assertNotEquals(sagaPublicacao, comando.sagaId());
        assertEquals(2, checkpoints.size());
        assertEquals(TIPO_EXECUCAO_COMPROMISSO, checkpoints.get(1).getTipoSaga());
    }

    @Test
    void aprovacaoPrincipalSemDadosDeOrigemFalhaAntesDeAlterarAOsOuASaga() {
        irPara(StatusOrdemServico.AGUARDANDO_APROVACAO);

        assertThrows(MensagemInvalidaException.class, () -> processador.processar(fato(
                "billing.quote.decision-recorded.v1", sagaPublicacao, Map.of("decisao", "APPROVE"))));

        assertEquals(StatusOrdemServico.AGUARDANDO_APROVACAO, os.getStatus());
        assertEquals("INICIAL", checkpoints.get(0).getStep());
        assertEquals(1, checkpoints.size());
        assertTrue(inbox.isEmpty());
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void decisaoPrincipalDesconhecidaEFalhaPermanente() {
        irPara(StatusOrdemServico.AGUARDANDO_APROVACAO);

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("billing.quote.decision-recorded.v1", sagaPublicacao,
                        Map.of("decisao", "MAYBE"))));
    }

    @Test
    void decisaoPrincipalAntesDaDisponibilidadeEReentregaTransitoria() {
        os.iniciarDiagnostico(LocalDateTime.now(CLOCK));

        assertThrows(IllegalStateException.class, () ->
                processador.processar(fato("billing.quote.decision-recorded.v1", sagaPublicacao,
                        Map.of("decisao", "APPROVE"))));
    }

    @Test
    void decisaoPrincipalDepoisDoFechamentoEFalhaPermanente() {
        irPara(StatusOrdemServico.EM_EXECUCAO);

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("billing.quote.decision-recorded.v1", sagaPublicacao,
                        Map.of("decisao", "REJECT"))));
    }

    @Test
    void recusaDoOrcamentoEncerraSemReparoENaoPublicaComando() {
        irPara(StatusOrdemServico.AGUARDANDO_APROVACAO);

        processador.processar(fato("billing.quote.decision-recorded.v1", sagaPublicacao,
                Map.of("decisao", "REJECT")));

        assertEquals(StatusOrdemServico.ENCERRADA_SEM_REPARO, os.getStatus());
        verifyNoInteractions(outboxWriter);
        assertEquals(1, checkpoints.size());
    }

    @Test
    void reservaPreparadaNaoAvancaAOsParaEmExecucao() {
        irPara(StatusOrdemServico.AGUARDANDO_EXECUCAO);
        UUID compromisso = novoCompromisso();

        processador.processar(fato("execution.commitment.prepared.v1", compromisso, Map.of()));

        assertEquals(StatusOrdemServico.AGUARDANDO_EXECUCAO, os.getStatus());
        assertEquals("PREPARADO", checkpoints.get(1).getStep());
    }

    @Test
    void preparacaoExigeCheckpointExistente() {
        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("execution.commitment.prepared.v1",
                        UUID.randomUUID(), Map.of())));
    }

    @Test
    void fatoComSagaDeOutraOrdemEFalhaPermanente() {
        SagaCheckpointEntity outro = checkpoint(UUID.randomUUID(), TIPO_EXECUCAO_COMPROMISSO,
                StatusSagaEnum.AGUARDANDO_RESULTADO.getValor());
        outro.setOrdemServicoId(999L);
        checkpoints.add(outro);

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("execution.commitment.prepared.v1",
                        outro.getSagaId(), Map.of())));
    }

    @Test
    void fatoSemSagaEFalhaPermanente() {
        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fatoSemSaga("billing.closure.confirmed.v1", Map.of())));
    }

    @Test
    void primeiroInicioFisicoAvancaEDuplicataDeOutraMensagemNaoDuplicaTransicao() {
        irPara(StatusOrdemServico.AGUARDANDO_EXECUCAO);
        UUID compromisso = novoCompromisso();

        processador.processar(fato("execution.work.started.v1", compromisso, Map.of()));
        processador.processar(fato("execution.work.started.v1", compromisso, Map.of()));

        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());
        verify(historico, times(1)).registrar(any());
    }

    @Test
    void inicioFisicoAntesDaAprovacaoEReentregaTransitoria() {
        assertThrows(IllegalStateException.class, () ->
                processador.processar(fato("execution.work.started.v1",
                        UUID.randomUUID(), Map.of())));
    }

    @Test
    void conclusaoDoUnicoCompromissoEnviaFechamentoComClosureIdEstavel() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();

        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of("evidencia", "ok")));

        var comando = comandoEnfileirado();
        assertEquals("billing.closure.freeze.v1", comando.tipoMensagem());
        assertEquals(DestinoSagaEnum.BILLING_COMMANDS.getFila(), comando.destino());
        SagaCheckpointEntity fechamento = checkpoints.get(checkpoints.size() - 1);
        assertEquals(TIPO_FECHAMENTO_OS, fechamento.getTipoSaga());
        assertNotNull(fechamento.getFechamentoId());
        assertEquals(fechamento.getFechamentoId().toString(), comando.payload().get("closureId"));
    }

    @Test
    void propostaAdicionalPendenteImpedeOFechamentoEPublicaOrcamentoAdicionalUmaVez() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        var proposta = Map.<String, Object>of("additionalRequestId", "req-1", "descricao", "pastilha");

        processador.processar(fato("execution.additional-work.proposed.v1", compromisso, proposta));
        processador.processar(fato("execution.additional-work.proposed.v1", compromisso, proposta));
        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of()));

        ArgumentCaptor<OutboxWriter.Comando> captor = ArgumentCaptor.forClass(OutboxWriter.Comando.class);
        verify(outboxWriter, times(1)).enfileirar(captor.capture());
        assertEquals("billing.additional-quote.publish.v1", captor.getValue().tipoMensagem());
        assertEquals("orcamento-adicional-req-1", captor.getValue().chaveIdempotencia());
    }

    @Test
    void propostaAdicionalSemRequestIdEFalhaPermanente() {
        irPara(StatusOrdemServico.EM_EXECUCAO);

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("execution.additional-work.proposed.v1",
                        UUID.randomUUID(), Map.of("descricao", "pastilha"))));
    }

    @Test
    void propostaAdicionalAntesDaExecucaoEReentregaTransitoria() {
        irPara(StatusOrdemServico.AGUARDANDO_EXECUCAO);

        assertThrows(IllegalStateException.class, () ->
                processador.processar(fato("execution.additional-work.proposed.v1",
                        UUID.randomUUID(), Map.of("additionalRequestId", "req-1"))));
    }

    @Test
    void propostaAdicionalDepoisDoFechamentoEFalhaPermanente() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        os.finalizarFechamentoComercial(LocalDateTime.now(CLOCK));

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("execution.additional-work.proposed.v1",
                        UUID.randomUUID(), Map.of("additionalRequestId", "req-1"))));
    }

    @Test
    void propostaAdicionalDuplicadaComOutraMensagemNaoCriaSegundoCheckpoint() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();

        processador.processar(fato(UUID.randomUUID(), "execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));
        int quantidade = checkpoints.size();
        processador.processar(fato(UUID.randomUUID(), "execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));

        assertEquals(quantidade, checkpoints.size());
        assertEquals(1, checkpoints.stream().filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga())).count());
    }

    @Test
    void orcamentoAdicionalDisponivelAtualizaCheckpointParaDecisaoHumana() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();

        processador.processar(fato("execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));
        SagaCheckpointEntity adicional = checkpoints.stream()
                .filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga()))
                .findFirst()
                .orElseThrow();

        processador.processar(fato("billing.additional-quote.available.v1", adicional.getSagaId(),
                Map.of("orcamentoId", 9, "versao", 2)));

        assertEquals(StatusSagaEnum.AGUARDANDO_DECISAO_HUMANA.getValor(), adicional.getStatus());
        assertEquals("AGUARDANDO_DECISAO_HUMANA", adicional.getStep());
        assertTrue(adicional.getPayloadJson().contains("\"orcamentoId\":\"9\""));
        assertTrue(adicional.getPayloadJson().contains("\"versao\":\"2\""));
        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());
    }

    @Test
    void adicionalRecusadoLiberaOFechamento() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));
        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of()));
        UUID sagaAdicional = checkpoints.stream().filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga()))
                .findFirst().orElseThrow().getSagaId();

        processador.processar(fato("billing.additional-quote.decision-recorded.v1", sagaAdicional,
                Map.of("decisao", "REJECT")));

        ArgumentCaptor<OutboxWriter.Comando> captor = ArgumentCaptor.forClass(OutboxWriter.Comando.class);
        verify(outboxWriter, times(2)).enfileirar(captor.capture());
        assertEquals("billing.closure.freeze.v1", captor.getAllValues().get(1).tipoMensagem());
    }

    @Test
    void adicionalAprovadoIniciaSagaDeCompromissoPropriaEMantemOEstadoGlobal() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));
        UUID sagaAdicional = checkpoints.stream().filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga()))
                .findFirst().orElseThrow().getSagaId();

        processador.processar(fato("billing.additional-quote.decision-recorded.v1", sagaAdicional,
                Map.of("decisao", "APPROVE", "orcamentoId", 9, "versao", 1)));

        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());
        assertEquals(2, checkpoints.stream().filter(c -> TIPO_EXECUCAO_COMPROMISSO.equals(c.getTipoSaga())).count());
    }

    @Test
    void decisaoAdicionalDesconhecidaEFalhaPermanente() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));
        UUID sagaAdicional = checkpoints.stream().filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga()))
                .findFirst().orElseThrow().getSagaId();

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("billing.additional-quote.decision-recorded.v1", sagaAdicional,
                        Map.of("decisao", "MAYBE"))));
    }

    @Test
    void decisaoAdicionalParaCheckpointDeOutroTipoEFalhaPermanente() {
        irPara(StatusOrdemServico.EM_EXECUCAO);

        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("billing.additional-quote.decision-recorded.v1", sagaPublicacao,
                        Map.of("decisao", "APPROVE"))));
    }

    @Test
    void decisaoAdicionalJaDecididaNaoAplicaNovamente() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));
        UUID sagaAdicional = checkpoints.stream().filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga()))
                .findFirst().orElseThrow().getSagaId();
        processador.processar(fato(UUID.randomUUID(), "billing.additional-quote.decision-recorded.v1", sagaAdicional,
                Map.of("decisao", "APPROVE")));

        processador.processar(fato(UUID.randomUUID(), "billing.additional-quote.decision-recorded.v1", sagaAdicional,
                Map.of("decisao", "APPROVE")));

        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());
        assertEquals(StatusSagaEnum.APROVADO.getValor(),
                checkpoints.stream().filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga())).findFirst().orElseThrow().getStatus());
    }

    @Test
    void fechamentoConfirmadoFinalizaAOsEResultadoDeClosureIdAntigoEIgnorado() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of()));
        SagaCheckpointEntity fechamento = checkpoints.get(checkpoints.size() - 1);

        processador.processar(fato("billing.closure.confirmed.v1", fechamento.getSagaId(),
                Map.of("closureId", UUID.randomUUID().toString())));
        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());

        processador.processar(fato("billing.closure.confirmed.v1", fechamento.getSagaId(),
                Map.of("closureId", fechamento.getFechamentoId().toString())));
        assertEquals(StatusOrdemServico.FINALIZADA, os.getStatus());
        assertEquals(StatusSagaEnum.CONFIRMADO.getValor(), fechamento.getStatus());
    }

    @Test
    void fechamentoConfirmadoSemClosureIdFinalizaAOs() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of()));
        SagaCheckpointEntity fechamento = checkpoints.get(checkpoints.size() - 1);

        processador.processar(fato("billing.closure.confirmed.v1", fechamento.getSagaId(), Map.of()));

        assertEquals(StatusOrdemServico.FINALIZADA, os.getStatus());
        assertEquals(StatusSagaEnum.CONFIRMADO.getValor(), fechamento.getStatus());
    }

    @Test
    void fechamentoJaConfirmadoNaoMudaStatusNovamente() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of()));
        SagaCheckpointEntity fechamento = checkpoints.get(checkpoints.size() - 1);
        processador.processar(fato("billing.closure.confirmed.v1", fechamento.getSagaId(),
                Map.of("closureId", fechamento.getFechamentoId().toString())));

        processador.processar(fato(UUID.randomUUID(), "billing.closure.confirmed.v1", fechamento.getSagaId(),
                Map.of("closureId", fechamento.getFechamentoId().toString())));

        assertEquals(StatusOrdemServico.FINALIZADA, os.getStatus());
        assertEquals(StatusSagaEnum.CONFIRMADO.getValor(), fechamento.getStatus());
    }

    @Test
    void fechamentoConflitadoAtualizaCheckpointParaReavaliar() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of()));
        SagaCheckpointEntity fechamento = checkpoints.get(checkpoints.size() - 1);

        processador.processar(fato("billing.closure.conflicted.v1", fechamento.getSagaId(),
                Map.of("closureId", fechamento.getFechamentoId().toString())));

        assertEquals(StatusSagaEnum.CONFLITO.getValor(), fechamento.getStatus());
        assertEquals("REAVALIAR", fechamento.getStep());
    }

    @Test
    void fechamentoAdiadoMantemOMesmoClosureIdParaReconciliacao() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.commitment.completed.v1", compromisso, Map.of()));
        SagaCheckpointEntity fechamento = checkpoints.get(checkpoints.size() - 1);
        UUID closureId = fechamento.getFechamentoId();

        processador.processar(fato("billing.closure.deferred.v1", fechamento.getSagaId(),
                Map.of("closureId", closureId.toString())));

        assertEquals(StatusSagaEnum.ADIADO.getValor(), fechamento.getStatus());
        assertEquals(closureId, fechamento.getFechamentoId());
        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());
    }

    @Test
    void tipoDeEventoNaoSuportadoEFalhaPermanente() {
        assertThrows(MensagemInvalidaException.class, () ->
                processador.processar(fato("billing.algo.desconhecido.v1", sagaPublicacao, Map.of())));
    }

    @Test
    void envelopeSemCamposObrigatoriosEFalhaPermanente() {
        assertThrows(MensagemInvalidaException.class, () -> processador.processar("{}"));
        assertThrows(MensagemInvalidaException.class, () -> processador.processar("nao-e-json"));
    }

    @Test
    void falhaNaOutboxDepoisDeAplicarNaoRegistraInbox() {
        os.iniciarDiagnostico(LocalDateTime.now(CLOCK));
        doThrow(new IllegalStateException("outbox indisponivel")).when(outboxWriter).enfileirar(any());

        assertThrows(IllegalStateException.class, () ->
                processador.processar(fato("execution.diagnosis.completed.v1", sagaPublicacao, Map.of())));

        assertTrue(inbox.isEmpty());
    }

    @Test
    void falhaAoSerializarCheckpointRetornaErroIllegado() throws JsonProcessingException {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        String corpo = fato("execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1"));
        ObjectMapper mapperComFalha = spy(mapper);
        doThrow(new JsonMappingException(null, "falha de serializacao"))
                .when(mapperComFalha)
                .writeValueAsString(any(Object.class));
        processador = new ProcessadorAcoesAtendimento(inboxRepository, identityRepository, checkpointRepository,
                ordemServicoGateway, historico, outboxWriter, mapperComFalha, CLOCK);

        IllegalStateException erro = assertThrows(IllegalStateException.class,
                () -> processador.processar(corpo));

        assertEquals("Não foi possível serializar o checkpoint", erro.getMessage());
        assertInstanceOf(JsonProcessingException.class, erro.getCause());
        assertTrue(inbox.isEmpty());
    }

    @Test
    void sha256IndisponivelRetornaErroIllegado() {
        String corpo = fato("execution.diagnosis.started.v1", sagaPublicacao, Map.of());

        try (MockedStatic<MessageDigest> messageDigest = mockStatic(MessageDigest.class)) {
            messageDigest.when(() -> MessageDigest.getInstance("SHA-256"))
                    .thenThrow(new NoSuchAlgorithmException("algoritmo indisponivel"));

            IllegalStateException erro = assertThrows(IllegalStateException.class,
                    () -> processador.processar(corpo));

            assertEquals("SHA-256 indisponível", erro.getMessage());
            assertInstanceOf(NoSuchAlgorithmException.class, erro.getCause());
        }

        assertTrue(inbox.isEmpty());
    }

    @Test
    void diagnosticoConcluidoSemPayloadUsaDiagnosticoVazio() {
        os.iniciarDiagnostico(LocalDateTime.now(CLOCK));

        processador.processar(fatoSemPayload("execution.diagnosis.completed.v1"));

        assertEquals(StatusOrdemServico.AGUARDANDO_ORCAMENTO, os.getStatus());
        assertEquals(List.of(5L),
                comandoEnfileirado().payload().get("servicoIds"));
    }

    @Test
    void diagnosticoConcluidoComPayloadNuloUsaDiagnosticoVazio() {
        os.iniciarDiagnostico(LocalDateTime.now(CLOCK));

        processador.processar(fato("execution.diagnosis.completed.v1", sagaPublicacao, null));

        assertEquals(StatusOrdemServico.AGUARDANDO_ORCAMENTO, os.getStatus());
    }

    @Test
    void checkpointSemSagaUsaCheckpointDaOrdemServico() {
        os.iniciarDiagnostico(LocalDateTime.now(CLOCK));

        processador.processar(fatoSemSaga("execution.diagnosis.completed.v1",
                Map.of("laudo", "freio")));

        assertEquals(StatusOrdemServico.AGUARDANDO_ORCAMENTO, os.getStatus());
    }

    @Test
    void conteudoInvalidoDoCheckpointFalhaSemCorromperEstado() {
        irPara(StatusOrdemServico.EM_EXECUCAO);
        UUID compromisso = novoCompromisso();
        processador.processar(fato("execution.additional-work.proposed.v1", compromisso,
                Map.of("additionalRequestId", "req-1")));
        SagaCheckpointEntity adicional = checkpoints.stream()
                .filter(c -> TIPO_ADICIONAL.equals(c.getTipoSaga()))
                .findFirst()
                .orElseThrow();
        adicional.setPayloadJson("{");

        assertThrows(IllegalStateException.class, () ->
                processador.processar(fato("billing.additional-quote.available.v1", adicional.getSagaId(),
                        Map.of("orcamentoId", 9, "versao", 1))));

        assertEquals(StatusOrdemServico.EM_EXECUCAO, os.getStatus());
    }

    // ---- apoio ----

    private void irPara(StatusOrdemServico alvo) {
        LocalDateTime agora = LocalDateTime.now(CLOCK);
        os.iniciarDiagnostico(agora);
        if (alvo == StatusOrdemServico.EM_DIAGNOSTICO) return;
        os.aguardarOrcamento(agora);
        if (alvo == StatusOrdemServico.AGUARDANDO_ORCAMENTO) return;
        os.aguardarAprovacao(agora);
        if (alvo == StatusOrdemServico.AGUARDANDO_APROVACAO) return;
        os.aprovarOrcamentoPrincipal(agora);
        if (alvo == StatusOrdemServico.AGUARDANDO_EXECUCAO) return;
        os.iniciarExecucao(agora);
    }

    private UUID novoCompromisso() {
        UUID id = UUID.randomUUID();
        SagaCheckpointEntity c = checkpoint(id, TIPO_EXECUCAO_COMPROMISSO, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor());
        c.setPayloadJson("{}");
        checkpoints.add(c);
        return id;
    }

    private SagaCheckpointEntity checkpoint(UUID sagaId, String tipo, String status) {
        SagaCheckpointEntity c = new SagaCheckpointEntity();
        c.setSagaId(sagaId);
        c.setOrdemServicoId(10L);
        c.setTipoSaga(tipo);
        c.setStatus(status);
        c.setStep("INICIAL");
        c.setVersaoAgregado(1);
        c.setCriadoEm(LocalDateTime.now(CLOCK));
        c.setAtualizadoEm(LocalDateTime.now(CLOCK));
        return c;
    }

    private String fato(String tipo, UUID sagaId, Map<String, Object> payload) {
        return fato(UUID.randomUUID(), tipo, sagaId, payload);
    }

    private String fato(UUID mensagemId, String tipo, UUID sagaId, Map<String, Object> payload) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("mensagemId", mensagemId.toString());
        envelope.put("tipoMensagem", tipo);
        envelope.put("ordemServicoId", "10");
        envelope.put("sagaId", sagaId.toString());
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("servicoOrigem", "execution");
        envelope.put("payload", payload);
        try {
            return mapper.writeValueAsString(envelope);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String fatoSemSaga(String tipo, Map<String, Object> payload) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("mensagemId", UUID.randomUUID().toString());
        envelope.put("tipoMensagem", tipo);
        envelope.put("ordemServicoId", "10");
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("servicoOrigem", "execution");
        envelope.put("payload", payload);
        return escreverEnvelope(envelope);
    }

    private String fatoSemPayload(String tipo) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("mensagemId", UUID.randomUUID().toString());
        envelope.put("tipoMensagem", tipo);
        envelope.put("ordemServicoId", "10");
        envelope.put("sagaId", sagaPublicacao.toString());
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("servicoOrigem", "execution");
        return escreverEnvelope(envelope);
    }

    private String fatoFase4(String tipo, UUID osId, UUID filialId, UUID sagaId, String tipoAgregado,
                             UUID idAgregado, long versao, long sequencia, Map<String, Object> dados) {
        return escreverEnvelope(envelopeFase4(tipo, osId, filialId, sagaId, tipoAgregado, idAgregado,
                versao, sequencia, dados));
    }

    private String fatoFase4SemDados(String tipo, UUID osId, UUID filialId, UUID sagaId, String tipoAgregado,
                                     UUID idAgregado, long versao, long sequencia) {
        Map<String, Object> envelope = envelopeFase4(tipo, osId, filialId, sagaId, tipoAgregado, idAgregado,
                versao, sequencia, Map.of());
        envelope.remove("dados");
        return escreverEnvelope(envelope);
    }

    private Map<String, Object> envelopeFase4(String tipo, UUID osId, UUID filialId, UUID sagaId,
                                               String tipoAgregado, UUID idAgregado, long versao,
                                               long sequencia, Map<String, Object> dados) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("naturezaMensagem", "event");
        envelope.put("tipoMensagem", tipo);
        envelope.put("versaoEsquema", 1);
        envelope.put("idMensagem", UUID.randomUUID().toString());
        envelope.put("servicoOrigem", tipo.startsWith("billing.") ? "billing" : "execution");
        envelope.put("ordemServicoId", osId.toString());
        envelope.put("filialId", filialId.toString());
        envelope.put("idSaga", sagaId.toString());
        envelope.put("correlationId", UUID.randomUUID().toString());
        envelope.put("idCausadora", UUID.randomUUID().toString());
        envelope.put("chaveIdempotencia", "f4-test-key-" + UUID.randomUUID());
        envelope.put("tipoAgregado", tipoAgregado);
        envelope.put("idAgregado", idAgregado.toString());
        envelope.put("versaoAgregado", versao);
        envelope.put("sequenciaPublicacao", sequencia);
        envelope.put("ocorridoEm", Instant.now(CLOCK).toString());
        envelope.put("dados", dados);
        return envelope;
    }

    private String escreverEnvelope(Map<String, Object> envelope) {
        try {
            return mapper.writeValueAsString(envelope);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private OutboxWriter.Comando comandoEnfileirado() {
        ArgumentCaptor<OutboxWriter.Comando> captor = ArgumentCaptor.forClass(OutboxWriter.Comando.class);
        verify(outboxWriter).enfileirar(captor.capture());
        return captor.getValue();
    }
}
