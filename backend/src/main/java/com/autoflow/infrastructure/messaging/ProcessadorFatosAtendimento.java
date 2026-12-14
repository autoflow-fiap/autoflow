package com.autoflow.infrastructure.messaging;

import com.autoflow.application.gateway.OrdemServicoGateway;
import com.autoflow.application.usecases.ordemservico.RegistrarHistoricoStatusOsService;
import com.autoflow.domain.ordemservico.OrdemServico;
import com.autoflow.domain.ordemservico.ServicoSolicitado;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import com.autoflow.infrastructure.persistence.entity.integration.InboxEntity;
import com.autoflow.infrastructure.persistence.entity.saga.SagaCheckpointEntity;
import com.autoflow.infrastructure.persistence.repository.InboxRepository;
import com.autoflow.infrastructure.persistence.repository.SagaCheckpointRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.autoflow.infrastructure.messaging.SagaConstantes.*;

/**
 * Limite transacional dos fatos recebidos por Atendimento. Cada fato grava, na mesma transação:
 * Inbox, transição da OS, histórico, checkpoint e o próximo comando na Outbox.
 * O consumidor só confirma a mensagem no SQS depois que este método retorna (commit).
 *
 * <p>{@link MensagemInvalidaException} é falha permanente (DLQ). Qualquer outra exceção é transitória,
 * inclusive transição ainda inválida por reordenação, que converge na redelivery.
 */
@Service
@RequiredArgsConstructor
public class ProcessadorFatosAtendimento {

    public enum Resultado { APLICADA, DUPLICADA }

    private final InboxRepository inboxRepository;
    private final SagaCheckpointRepository checkpointRepository;
    private final OrdemServicoGateway ordemServicoGateway;
    private final RegistrarHistoricoStatusOsService registrarHistoricoStatusOs;
    private final OutboxWriter outboxWriter;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Transactional
    public Resultado processar(String corpo) {
        EnvelopeFato fato = EnvelopeFato.ler(objectMapper, corpo);
        String hash = sha256(corpo);

        var existente = inboxRepository.findByMensagemId(fato.mensagemId());
        if (existente.isPresent()) {
            if (existente.get().getHashConteudo().equals(hash)) return Resultado.DUPLICADA;
            throw new MensagemInvalidaException(
                    "Mensagem " + fato.mensagemId() + " reenviada com conteúdo diferente");
        }

        OrdemServico os = ordemServicoGateway.findByIdForUpdate(fato.ordemServicoId())
                .orElseThrow(() -> new MensagemInvalidaException(
                        "OS não encontrada para o fato: " + fato.ordemServicoId()));
        StatusOrdemServico antes = os.getStatus();
        LocalDateTime agora = LocalDateTime.now(clock);

        aplicar(os, fato, agora);

        if (os.getStatus() != antes) {
            registrarHistoricoStatusOs.registrar(ordemServicoGateway.save(os));
        }
        registrarInbox(fato, hash, agora);
        return Resultado.APLICADA;
    }

    private void aplicar(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        switch (fato.tipo()) {
            case "execution.diagnosis.started.v1" -> diagnosticoIniciado(os, fato, agora);
            case "execution.diagnosis.completed.v1" -> diagnosticoConcluido(os, fato, agora);
            case "billing.quote.available.v1" -> orcamentoDisponivel(os, fato, agora);
            case "billing.quote.decision-recorded.v1" -> decisaoPrincipal(os, fato, agora);
            case "execution.commitment.prepared.v1" -> compromissoPreparado(os, fato);
            case "execution.work.started.v1" -> trabalhoIniciado(os, fato, agora);
            case "execution.commitment.completed.v1" -> compromissoConcluido(os, fato);
            case "execution.additional-work.proposed.v1" -> propostaAdicional(os, fato);
            case "billing.additional-quote.available.v1" -> adicionalDisponivel(os, fato);
            case "billing.additional-quote.decision-recorded.v1" -> decisaoAdicional(os, fato);
            case "billing.closure.confirmed.v1" -> fechamentoConfirmado(os, fato, agora);
            case "billing.closure.conflicted.v1" -> fechamentoResultado(os, fato, STATUS_CONFLITO, "REAVALIAR");
            case "billing.closure.deferred.v1" -> fechamentoResultado(os, fato, STATUS_ADIADO, "RECONCILIAR");
            default -> throw new MensagemInvalidaException("Tipo de evento não suportado: " + fato.tipo());
        }
    }

    // ---- Diagnóstico e orçamento principal ----

    private void diagnosticoIniciado(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        if (rank(os.getStatus()) >= 1) return;
        os.iniciarDiagnostico(agora);
        atualizar(checkpointDaOs(os, fato), STATUS_AGUARDANDO_RESULTADO, "DIAGNOSTICO_INICIADO", null);
    }

    private void diagnosticoConcluido(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        if (rank(os.getStatus()) >= 2) return;
        os.aguardarOrcamento(agora);
        SagaCheckpointEntity checkpoint = checkpointDaOs(os, fato);
        atualizar(checkpoint, STATUS_AGUARDANDO_RESULTADO, "ORCAMENTO_SOLICITADO", null);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tipoOrcamento", "PRINCIPAL");
        payload.put("servicoIds", servicoIds(os));
        payload.put("diagnostico", paraMapa(fato.payload()));
        comando(DESTINO_BILLING_COMMANDS, "billing.quote.publish.v1", os, checkpoint.getSagaId(), fato,
                "orcamento-principal-" + os.getId(), payload);
    }

    private void orcamentoDisponivel(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        if (rank(os.getStatus()) >= 3) return;
        if (os.getStatus() != StatusOrdemServico.AGUARDANDO_ORCAMENTO) {
            throw new IllegalStateException("Orçamento disponível antes da conclusão do diagnóstico; aguardar reentrega");
        }
        os.aguardarAprovacao(agora);
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("orcamentoId", texto(fato.payload(), "orcamentoId"));
        extra.put("versao", texto(fato.payload(), "versao"));
        atualizar(checkpointDaOs(os, fato), STATUS_AGUARDANDO_DECISAO_HUMANA, "AGUARDANDO_DECISAO_HUMANA", extra);
    }

    private void decisaoPrincipal(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        String decisao = texto(fato.payload(), "decisao");
        boolean aprovar = "APPROVE".equalsIgnoreCase(decisao);
        if (!aprovar && !"REJECT".equalsIgnoreCase(decisao)) {
            throw new MensagemInvalidaException("Decisão de orçamento desconhecida: " + decisao);
        }
        StatusOrdemServico status = os.getStatus();
        boolean encerrada = status == StatusOrdemServico.ENCERRADA_SEM_REPARO
                || status == StatusOrdemServico.ENTREGUE_SEM_REPARO;
        if ((aprovar && encerrada) || (!aprovar && rank(status) >= 4 && !encerrada)) {
            throw new MensagemInvalidaException("Decisão conflitante com o estado atual da OS: " + status);
        }
        if (rank(status) >= 4) return;
        if (status != StatusOrdemServico.AGUARDANDO_APROVACAO) {
            throw new IllegalStateException("Decisão antes da disponibilização do orçamento; aguardar reentrega");
        }
        SagaCheckpointEntity checkpoint = checkpointDaOs(os, fato);
        if (aprovar) {
            os.aprovarOrcamentoPrincipal(agora);
            atualizar(checkpoint, STATUS_CONCLUIDA, "DECISAO_APROVADA", null);
            String chave = "principal:" + texto(fato.payload(), "orcamentoId") + ":" + texto(fato.payload(), "versao");
            iniciarCompromisso(os, fato, "PRINCIPAL", chave, fato.payload());
        } else {
            os.finalizarPorOrcamentoRecusado(agora);
            atualizar(checkpoint, STATUS_CONCLUIDA, "DECISAO_RECUSADA", null);
        }
    }

    // ---- Execução por compromisso ----

    private void iniciarCompromisso(OrdemServico os, EnvelopeFato fato, String tipo, String chave, JsonNode origem) {
        UUID sagaId = idDeterministico("compromisso:" + os.getId() + ":" + chave);
        if (checkpointRepository.findBySagaId(sagaId).isPresent()) return;

        Map<String, Object> conteudo = new LinkedHashMap<>();
        conteudo.put("tipoCompromisso", tipo);
        conteudo.put("chave", chave);
        conteudo.put("orcamentoId", texto(origem, "orcamentoId"));
        conteudo.put("versao", texto(origem, "versao"));
        criarCheckpoint(sagaId, os.getId(), TIPO_EXECUCAO_COMPROMISSO, STATUS_AGUARDANDO_RESULTADO,
                "PREPARACAO_SOLICITADA", conteudo);

        Map<String, Object> payload = new LinkedHashMap<>(conteudo);
        payload.put("servicoIds", servicoIds(os));
        comando(DESTINO_EXECUTION_COMMANDS, "execution.commitment.prepare.v1", os, sagaId, fato,
                "compromisso-" + chave, payload);
    }

    private void compromissoPreparado(OrdemServico os, EnvelopeFato fato) {
        atualizar(checkpointObrigatorio(os, fato), STATUS_AGUARDANDO_RESULTADO, "PREPARADO", null);
    }

    private void trabalhoIniciado(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        StatusOrdemServico status = os.getStatus();
        if (status == StatusOrdemServico.AGUARDANDO_EXECUCAO) {
            os.iniciarExecucao(agora);
        } else if (rank(status) < 4) {
            throw new IllegalStateException("Início de trabalho antes da aprovação; aguardar reentrega");
        }
        atualizar(checkpointObrigatorio(os, fato), STATUS_AGUARDANDO_RESULTADO, "TRABALHO_INICIADO", null);
    }

    private void compromissoConcluido(OrdemServico os, EnvelopeFato fato) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("evidencias", paraMapa(fato.payload()));
        atualizar(checkpointObrigatorio(os, fato), STATUS_CONCLUIDA, "CONCLUIDO", extra);
        avaliarFechamento(os, fato);
    }

    // ---- Adicionais ----

    private void propostaAdicional(OrdemServico os, EnvelopeFato fato) {
        String requestId = texto(fato.payload(), "additionalRequestId");
        if (requestId.isBlank()) throw new MensagemInvalidaException("Proposta adicional sem additionalRequestId");
        if (rank(os.getStatus()) >= 6) {
            throw new MensagemInvalidaException("Proposta adicional recebida após o fechamento da OS");
        }
        if (rank(os.getStatus()) < 5) {
            throw new IllegalStateException("Proposta adicional antes do início da execução; aguardar reentrega");
        }
        UUID sagaId = idDeterministico("adicional:" + os.getId() + ":" + requestId);
        if (checkpointRepository.findBySagaId(sagaId).isPresent()) return;

        Map<String, Object> conteudo = new LinkedHashMap<>();
        conteudo.put("additionalRequestId", requestId);
        conteudo.put("proposta", paraMapa(fato.payload()));
        criarCheckpoint(sagaId, os.getId(), TIPO_ADICIONAL, STATUS_AGUARDANDO_RESULTADO,
                "ORCAMENTO_ADICIONAL_SOLICITADO", conteudo);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tipoOrcamento", "ADICIONAL");
        payload.put("additionalRequestId", requestId);
        payload.put("proposta", paraMapa(fato.payload()));
        comando(DESTINO_BILLING_COMMANDS, "billing.additional-quote.publish.v1", os, sagaId, fato,
                "orcamento-adicional-" + requestId, payload);
    }

    private void adicionalDisponivel(OrdemServico os, EnvelopeFato fato) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("orcamentoId", texto(fato.payload(), "orcamentoId"));
        extra.put("versao", texto(fato.payload(), "versao"));
        atualizar(checkpointObrigatorio(os, fato), STATUS_AGUARDANDO_DECISAO_HUMANA,
                "AGUARDANDO_DECISAO_HUMANA", extra);
    }

    private void decisaoAdicional(OrdemServico os, EnvelopeFato fato) {
        SagaCheckpointEntity checkpoint = checkpointObrigatorio(os, fato);
        if (!TIPO_ADICIONAL.equals(checkpoint.getTipoSaga())) {
            throw new MensagemInvalidaException("Decisão adicional para checkpoint de outro tipo");
        }
        if (STATUS_APROVADO.equals(checkpoint.getStatus()) || STATUS_RECUSADO.equals(checkpoint.getStatus())) return;

        String decisao = texto(fato.payload(), "decisao");
        if ("APPROVE".equalsIgnoreCase(decisao)) {
            atualizar(checkpoint, STATUS_APROVADO, "DECISAO_APROVADA", null);
            String requestId = texto(lerConteudo(checkpoint), "additionalRequestId");
            iniciarCompromisso(os, fato, "ADICIONAL", "adicional:" + requestId, fato.payload());
        } else if ("REJECT".equalsIgnoreCase(decisao)) {
            atualizar(checkpoint, STATUS_RECUSADO, "DECISAO_RECUSADA", null);
            avaliarFechamento(os, fato);
        } else {
            throw new MensagemInvalidaException("Decisão de adicional desconhecida: " + decisao);
        }
    }

    // ---- Fechamento ----

    /**
     * Só envia o fechamento quando todos os compromissos conhecidos estão concluídos e nenhuma proposta
     * adicional conhecida está sem decisão. A corrida com uma proposta ainda em trânsito é arbitrada por
     * Billing (CONFLICTED/DEFERRED), sem barreira fence/unfence (fora da doc 02).
     */
    private void avaliarFechamento(OrdemServico os, EnvelopeFato fato) {
        if (os.getStatus() != StatusOrdemServico.EM_EXECUCAO) return;
        List<SagaCheckpointEntity> compromissos =
                checkpointRepository.findByOrdemServicoIdAndTipoSaga(os.getId(), TIPO_EXECUCAO_COMPROMISSO);
        if (compromissos.isEmpty()
                || compromissos.stream().anyMatch(c -> !STATUS_CONCLUIDA.equals(c.getStatus()))) return;
        List<SagaCheckpointEntity> adicionais =
                checkpointRepository.findByOrdemServicoIdAndTipoSaga(os.getId(), TIPO_ADICIONAL);
        if (adicionais.stream().anyMatch(a -> STATUS_AGUARDANDO_RESULTADO.equals(a.getStatus())
                || STATUS_AGUARDANDO_DECISAO_HUMANA.equals(a.getStatus()))) return;

        SagaCheckpointEntity fechamento = checkpointRepository
                .findByOrdemServicoIdAndTipoSaga(os.getId(), TIPO_FECHAMENTO_OS).stream().findFirst().orElse(null);
        if (fechamento != null && !STATUS_CONFLITO.equals(fechamento.getStatus())) return;

        UUID closureId = UUID.randomUUID();
        List<Map<String, Object>> esperados = new ArrayList<>();
        for (SagaCheckpointEntity c : compromissos) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("commitmentSagaId", c.getSagaId().toString());
            item.put("compromisso", paraMapa(lerConteudo(c)));
            esperados.add(item);
        }
        List<Map<String, Object>> decididos = new ArrayList<>();
        for (SagaCheckpointEntity a : adicionais) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("additionalRequestId", texto(lerConteudo(a), "additionalRequestId"));
            item.put("decisao", a.getStatus());
            decididos.add(item);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("closureId", closureId.toString());
        payload.put("compromissos", esperados);
        payload.put("adicionais", decididos);

        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("comandoFechamento", payload);
        UUID sagaId = fechamento != null ? fechamento.getSagaId() : idDeterministico("fechamento:" + os.getId());
        if (fechamento == null) {
            fechamento = criarCheckpoint(sagaId, os.getId(), TIPO_FECHAMENTO_OS, STATUS_AGUARDANDO_RESULTADO,
                    "FECHAMENTO_SOLICITADO", extra);
        } else {
            atualizar(fechamento, STATUS_AGUARDANDO_RESULTADO, "FECHAMENTO_SOLICITADO", extra);
        }
        fechamento.setIdFechamento(closureId);
        checkpointRepository.save(fechamento);
        comando(DESTINO_BILLING_COMMANDS, "billing.closure.freeze.v1", os, sagaId, fato,
                "fechamento-" + closureId, payload);
    }

    private void fechamentoConfirmado(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        SagaCheckpointEntity checkpoint = checkpointObrigatorio(os, fato);
        if (fechamentoAntigo(checkpoint, fato)) return;
        if (rank(os.getStatus()) < 6) os.finalizarFechamentoComercial(agora);
        atualizar(checkpoint, STATUS_CONFIRMADO, "FECHAMENTO_CONFIRMADO", null);
    }

    private void fechamentoResultado(OrdemServico os, EnvelopeFato fato, String status, String etapa) {
        SagaCheckpointEntity checkpoint = checkpointObrigatorio(os, fato);
        if (fechamentoAntigo(checkpoint, fato) || STATUS_CONFIRMADO.equals(checkpoint.getStatus())) return;
        atualizar(checkpoint, status, etapa, null);
    }

    /** Resultado de um closureId diferente do atual do checkpoint é resposta atrasada e é ignorado. */
    private boolean fechamentoAntigo(SagaCheckpointEntity checkpoint, EnvelopeFato fato) {
        String closureId = texto(fato.payload(), "closureId");
        return !closureId.isBlank() && checkpoint.getIdFechamento() != null
                && !closureId.equals(checkpoint.getIdFechamento().toString());
    }

    // ---- Infra interna ----

    private SagaCheckpointEntity checkpointObrigatorio(OrdemServico os, EnvelopeFato fato) {
        if (fato.sagaId() == null) throw new MensagemInvalidaException("Fato sem sagaId");
        SagaCheckpointEntity checkpoint = checkpointRepository.findBySagaId(fato.sagaId())
                .orElseThrow(() -> new MensagemInvalidaException("Checkpoint inexistente para a Saga " + fato.sagaId()));
        if (!checkpoint.getOrdemServicoId().equals(os.getId())) {
            throw new MensagemInvalidaException("Saga " + fato.sagaId() + " não pertence à OS " + os.getId());
        }
        return checkpoint;
    }

    /** Checkpoint da Saga de publicação do orçamento: pelo sagaId do fato ou, na falta dele, pelo tipo na OS. */
    private SagaCheckpointEntity checkpointDaOs(OrdemServico os, EnvelopeFato fato) {
        if (fato.sagaId() != null) return checkpointObrigatorio(os, fato);
        return checkpointRepository.findByOrdemServicoIdAndTipoSaga(os.getId(), TIPO_PUBLICACAO_ORCAMENTO)
                .stream().findFirst()
                .orElseThrow(() -> new MensagemInvalidaException("OS sem checkpoint de publicação do orçamento"));
    }

    private SagaCheckpointEntity criarCheckpoint(UUID sagaId, Long osId, String tipo, String status, String etapa,
                                                 Map<String, Object> conteudo) {
        LocalDateTime agora = LocalDateTime.now(clock);
        SagaCheckpointEntity c = new SagaCheckpointEntity();
        c.setSagaId(sagaId);
        c.setOrdemServicoId(osId);
        c.setTipoSaga(tipo);
        c.setStatus(status);
        c.setStep(etapa);
        c.setConteudoJson(json(conteudo));
        c.setVersaoAgregado(1);
        c.setCriadoEm(agora);
        c.setAtualizadoEm(agora);
        return checkpointRepository.save(c);
    }

    private void atualizar(SagaCheckpointEntity c, String status, String etapa, Map<String, Object> extra) {
        c.setStatus(status);
        c.setStep(etapa);
        c.setVersaoAgregado(c.getVersaoAgregado() + 1);
        c.setAtualizadoEm(LocalDateTime.now(clock));
        if (extra != null && !extra.isEmpty()) {
            ObjectNode atual = lerConteudo(c);
            extra.forEach((chave, valor) -> atual.set(chave, objectMapper.valueToTree(valor)));
            c.setConteudoJson(atual.toString());
        }
        checkpointRepository.save(c);
    }

    private ObjectNode lerConteudo(SagaCheckpointEntity c) {
        try {
            if (c.getConteudoJson() == null || c.getConteudoJson().isBlank()) return objectMapper.createObjectNode();
            return (ObjectNode) objectMapper.readTree(c.getConteudoJson());
        } catch (JsonProcessingException | ClassCastException exception) {
            throw new IllegalStateException("Conteúdo de checkpoint inválido: " + c.getSagaId(), exception);
        }
    }

    private void comando(String destino, String tipo, OrdemServico os, UUID sagaId, EnvelopeFato causa,
                         String chave, Map<String, Object> payload) {
        outboxWriter.enfileirar(new OutboxWriter.Comando(destino, tipo, os.getId(), sagaId,
                causa.correlationId(), causa.mensagemId(), chave, payload));
    }

    private void registrarInbox(EnvelopeFato fato, String hash, LocalDateTime agora) {
        InboxEntity inbox = new InboxEntity();
        inbox.setMensagemId(fato.mensagemId());
        inbox.setTipoMensagem(fato.tipo());
        inbox.setServicoOrigem(fato.servicoOrigem());
        inbox.setCorrelationId(fato.correlationId());
        inbox.setSagaId(fato.sagaId());
        inbox.setHashConteudo(hash);
        inbox.setProcessadoEm(agora);
        inbox.setCriadoEm(agora);
        inboxRepository.save(inbox);
    }

    private UUID idDeterministico(String semente) {
        return UUID.nameUUIDFromBytes(semente.getBytes(StandardCharsets.UTF_8));
    }

    private List<Long> servicoIds(OrdemServico os) {
        return os.getServicosSolicitados().stream().map(ServicoSolicitado::getServicoId).toList();
    }

    private Map<String, Object> paraMapa(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return Map.of();
        return objectMapper.convertValue(node, new TypeReference<Map<String, Object>>() { });
    }

    private String texto(JsonNode node, String campo) {
        return node == null ? "" : node.path(campo).asText("");
    }

    private String json(Map<String, Object> mapa) {
        try {
            return objectMapper.writeValueAsString(mapa);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Não foi possível serializar o checkpoint", exception);
        }
    }

    /** Posição no caminho principal; fatos já superados são tratados como no-op (duplicata/estado posterior). */
    static int rank(StatusOrdemServico status) {
        return switch (status) {
            case RECEBIDA -> 0;
            case EM_DIAGNOSTICO -> 1;
            case AGUARDANDO_ORCAMENTO -> 2;
            case AGUARDANDO_APROVACAO -> 3;
            case AGUARDANDO_EXECUCAO, ENCERRADA_SEM_REPARO -> 4;
            case EM_EXECUCAO, ENTREGUE_SEM_REPARO -> 5;
            case FINALIZADA -> 6;
            case ENTREGUE -> 7;
        };
    }

    private String sha256(String corpo) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(corpo.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível", exception);
        }
    }
}
