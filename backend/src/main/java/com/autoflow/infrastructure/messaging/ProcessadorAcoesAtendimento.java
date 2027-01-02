package com.autoflow.infrastructure.messaging;

import com.autoflow.application.gateway.OrdemServicoGateway;
import com.autoflow.application.usecases.ordemservico.RegistrarHistoricoStatusOsService;
import com.autoflow.domain.ordemservico.OrdemServico;
import com.autoflow.domain.ordemservico.ServicoSolicitado;
import com.autoflow.domain.ordemservico.StatusOrdemServico;
import com.autoflow.infrastructure.messaging.enums.DestinoSagaEnum;
import com.autoflow.infrastructure.messaging.enums.StatusSagaEnum;
import com.autoflow.infrastructure.persistence.entity.integration.InboxEntity;
import com.autoflow.infrastructure.persistence.entity.saga.SagaCheckpointEntity;
import com.autoflow.infrastructure.persistence.repository.InboxRepository;
import com.autoflow.infrastructure.persistence.repository.OrdemServicoIdentityRepository;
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
 * Limite transacional das acoes recebidas por Atendimento. Cada fato grava, na mesma transação:
 * Inbox, transição da OS, histórico, checkpoint e o próximo comando na Outbox.
 * O consumidor só confirma a mensagem no SQS depois que este método retorna (commit).
 *
 * <p>{@link MensagemInvalidaException} é falha permanente (DLQ). Qualquer outra exceção é transitória,
 * inclusive transição ainda inválida por reordenação, que converge na redelivery.
 */
@Service
@RequiredArgsConstructor
public class ProcessadorAcoesAtendimento {

    public enum Resultado { APLICADA, DUPLICADA }

    private final InboxRepository inboxRepository;
    private final OrdemServicoIdentityRepository identityRepository;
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

        Long ordemServicoId = fato.ordemServicoId();
        if (fato.osId() != null) {
            var identity = identityRepository.findByOsId(fato.osId())
                    .orElseThrow(() -> new MensagemInvalidaException("OS externa não registrada: " + fato.osId()));
            if (!identity.getFilialId().equals(fato.filialId())) {
                throw new MensagemInvalidaException("Filial do evento não corresponde à identidade persistida da OS");
            }
            ordemServicoId = identity.getOrdemServicoId();
        }
        Long localOrderId = ordemServicoId;
        OrdemServico os = ordemServicoGateway.findByIdForUpdate(localOrderId)
                .orElseThrow(() -> new MensagemInvalidaException(
                        "OS não encontrada para o fato: " + localOrderId));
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
            case "execution.commitment.preparation-result.v1" -> compromissoPreparado(os, fato);
            case "execution.work.started.v1" -> trabalhoIniciado(os, fato, agora);
            case "execution.commitment.completed.v1" -> compromissoConcluido(os, fato);
            case "execution.additional-work.proposed.v1" -> propostaAdicional(os, fato);
            case "billing.additional-quote.available.v1" -> adicionalDisponivel(os, fato);
            case "billing.additional-quote.decision-recorded.v1" -> decisaoAdicional(os, fato);
            case "billing.closure.confirmed.v1" -> fechamentoConfirmado(os, fato, agora);
            case "billing.closure.conflicted.v1" -> fechamentoResultado(os, fato, StatusSagaEnum.CONFLITO.getValor(), "REAVALIAR");
            case "billing.closure.deferred.v1" -> fechamentoResultado(os, fato, StatusSagaEnum.ADIADO.getValor(), "RECONCILIAR");
            default -> throw new MensagemInvalidaException("Tipo de evento não suportado: " + fato.tipo());
        }
    }

    // ---- Diagnóstico e orçamento principal ----

    private void diagnosticoIniciado(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        if (rank(os.getStatus()) >= 1) return;
        os.iniciarDiagnostico(agora);
        atualizar(checkpointDaOs(os, fato), StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "DIAGNOSTICO_INICIADO", null);
    }

    private void diagnosticoConcluido(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        if (rank(os.getStatus()) >= 2) return;
        os.aguardarOrcamento(agora);
        SagaCheckpointEntity checkpoint = checkpointDaOs(os, fato);

        Map<String, Object> payload = new LinkedHashMap<>();
        UUID quoteId = null;
        long quoteRevision = 1;
        if (fato.osId() != null) {
            UUID diagnosisId = UUID.fromString(texto(fato.payload(), "diagnosticoId"));
            int diagnosisRevision = fato.payload().path("revisaoDiagnostico").asInt(1);
            quoteId = idDeterministico("quote:" + checkpoint.getSagaId());
            List<Map<String, Object>> linhas = new ArrayList<>();
            List<Map<String, Object>> trabalhoSnapshot = new ArrayList<>();
            JsonNode trabalhoProposto = fato.payload().path("trabalhoProposto");
            if (!trabalhoProposto.isArray() || trabalhoProposto.isEmpty()) {
                throw new MensagemInvalidaException("Diagnóstico concluído sem trabalhoProposto");
            }
            int indiceLinha = 0;
            for (JsonNode linha : trabalhoProposto) {
                String itemCatalogoId = texto(linha, "itemCatalogoId");
                UUID.fromString(itemCatalogoId);
                UUID idItemTrabalho = idDeterministico("work-item:" + diagnosisId + ":" + itemCatalogoId
                        + ":" + indiceLinha);
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("descricao", texto(linha, "descricaoCongelada"));
                item.put("quantidade", linha.path("quantidade").asDouble());
                item.put("valorUnitarioReferencia", texto(linha, "valorUnitarioReferencia"));
                item.put("moeda", texto(linha, "moeda"));
                linhas.add(item);
                Map<String, Object> trabalho = new LinkedHashMap<>();
                trabalho.put("idItemTrabalho", idItemTrabalho.toString());
                trabalho.put("itemCatalogoId", itemCatalogoId);
                trabalho.put("quantidade", linha.path("quantidade").decimalValue());
                trabalhoSnapshot.add(trabalho);
                indiceLinha++;
            }
            payload.put("idOrcamento", quoteId.toString());
            payload.put("revisaoOrcamento", quoteRevision);
            payload.put("tipo", "MAIN");
            payload.put("referenciaOrigem", Map.of("tipo", "DIAGNOSIS", "identificador", diagnosisId.toString(),
                    "revisao", diagnosisRevision));
            payload.put("linhas", linhas);
            Map<String, Object> checkpointData = new LinkedHashMap<>();
            checkpointData.put("orcamentoId", quoteId.toString());
            checkpointData.put("versao", quoteRevision);
            checkpointData.put("diagnosticoId", diagnosisId.toString());
            checkpointData.put("revisaoDiagnostico", diagnosisRevision);
            checkpointData.put("trabalhoProposto", trabalhoSnapshot);
            atualizar(checkpoint, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "ORCAMENTO_SOLICITADO", checkpointData);
        } else {
            payload.put("tipoOrcamento", "PRINCIPAL");
            payload.put("ordemServicoId", os.getId());
            payload.put("numeroOs", os.getNumeroOs());
            payload.put("cliente", Map.of(
                    "nome", os.getCliente().getNome(),
                    "cpfCnpj", os.getCliente().getCpfCnpj(),
                    "email", os.getCliente().getEmail(),
                    "telefone", os.getCliente().getTelefone() == null ? "" : os.getCliente().getTelefone()));
            payload.put("veiculo", os.getVeiculo() == null ? Map.of() : Map.of(
                    "placa", os.getVeiculo().placa(),
                    "marca", os.getVeiculo().marca() == null ? "" : os.getVeiculo().marca(),
                    "modelo", os.getVeiculo().modelo() == null ? "" : os.getVeiculo().modelo(),
                    "ano", os.getVeiculo().ano() == null ? 0 : os.getVeiculo().ano()));
            payload.put("servicoIds", servicoIds(os));
            payload.put("diagnostico", paraMapa(fato.payload()));
            atualizar(checkpoint, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "ORCAMENTO_SOLICITADO", null);
        }
        comando(DestinoSagaEnum.BILLING_COMMANDS.getFila(), "billing.quote.publish.v1", os, checkpoint.getSagaId(), fato,
                quoteId == null ? "orcamento-principal-" + os.getId() : "quote-publish:" + os.getId(), payload,
                quoteId == null ? null : "quote", quoteId, quoteRevision);
    }

    private void orcamentoDisponivel(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        if (rank(os.getStatus()) >= 3) return;
        if (os.getStatus() != StatusOrdemServico.AGUARDANDO_ORCAMENTO) {
            throw new IllegalStateException("Orçamento disponível antes da conclusão do diagnóstico; aguardar reentrega");
        }
        if (fato.osId() != null) {
            ObjectNode esperado = lerConteudo(checkpointDaOs(os, fato));
            String expectedId = esperado.path("orcamentoId").asText("");
            int expectedRevision = esperado.path("versao").asInt(0);
            if (!expectedId.equals(texto(fato.payload(), "idOrcamento"))
                    || expectedRevision != fato.payload().path("revisaoOrcamento").asInt(0)
                    || !"MAIN".equals(texto(fato.payload(), "tipo"))) {
                throw new MensagemInvalidaException("Evento billing.quote.available não corresponde à revisão publicada");
            }
        }
        os.aguardarAprovacao(agora);
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("orcamentoId", fato.osId() == null ? texto(fato.payload(), "orcamentoId")
                : texto(fato.payload(), "idOrcamento"));
        extra.put("versao", fato.osId() == null ? texto(fato.payload(), "versao")
                : fato.payload().path("revisaoOrcamento").asInt());
        atualizar(checkpointDaOs(os, fato), StatusSagaEnum.AGUARDANDO_DECISAO_HUMANA.getValor(), "AGUARDANDO_DECISAO_HUMANA", extra);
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
        if (aprovar) validarPayloadOrigemCompromisso(fato, fato.payload(), true);
        SagaCheckpointEntity checkpoint = checkpointDaOs(os, fato);
        if (fato.osId() != null) {
            ObjectNode esperado = lerConteudo(checkpoint);
            String quoteId = texto(fato.payload(), "idOrcamento");
            int revision = fato.payload().path("revisaoOrcamento").asInt(0);
            if (!esperado.path("orcamentoId").asText("").equals(quoteId)
                    || esperado.path("versao").asInt(0) != revision) {
                throw new MensagemInvalidaException("Decisão não corresponde à revisão principal aguardada");
            }
        }
        if (aprovar) {
            os.aprovarOrcamentoPrincipal(agora);
            atualizar(checkpoint, StatusSagaEnum.CONCLUIDA.getValor(), "DECISAO_APROVADA", null);
            String quoteId = fato.osId() == null ? texto(fato.payload(), "orcamentoId")
                    : texto(fato.payload(), "idOrcamento");
            String quoteRevision = fato.osId() == null ? texto(fato.payload(), "versao")
                    : texto(fato.payload(), "revisaoOrcamento");
            String chave = "principal:" + quoteId + ":" + quoteRevision;
            iniciarCompromisso(os, fato, "PRINCIPAL", chave, fato.payload());
        } else {
            os.finalizarPorOrcamentoRecusado(agora);
            atualizar(checkpoint, StatusSagaEnum.CONCLUIDA.getValor(), "DECISAO_RECUSADA", null);
        }
    }

    // ---- Execução por compromisso ----

    private void iniciarCompromisso(OrdemServico os, EnvelopeFato fato, String tipo, String chave, JsonNode origem) {
        validarPayloadOrigemCompromisso(fato, origem, "PRINCIPAL".equals(tipo));
        UUID sagaId = idDeterministico("compromisso:" + os.getId() + ":" + chave);
        if (checkpointRepository.findBySagaId(sagaId).isPresent()) return;

        Map<String, Object> conteudo = new LinkedHashMap<>();
        conteudo.put("tipoCompromisso", tipo);
        conteudo.put("chave", chave);
        String orcamentoId = fato.osId() == null ? texto(origem, "orcamentoId") : texto(origem, "idOrcamento");
        int revisaoOrcamento = fato.osId() == null ? origem.path("versao").asInt(0)
                : origem.path("revisaoOrcamento").asInt(0);
        conteudo.put("orcamentoId", orcamentoId);
        conteudo.put("versao", revisaoOrcamento);
        criarCheckpoint(sagaId, os.getId(), TIPO_EXECUCAO_COMPROMISSO, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(),
                "PREPARACAO_SOLICITADA", conteudo);

        Map<String, Object> payload = new LinkedHashMap<>(conteudo);
        if (fato.osId() != null) {
            UUID commitmentId = UUID.fromString(texto(origem, "idCompromisso"));
            int commitmentRevision = origem.path("revisaoCompromisso").asInt(0);
            if (commitmentRevision < 1) throw new MensagemInvalidaException("revisaoCompromisso invalida");
            UUID reservationId = idDeterministico("reservation:" + commitmentId + ":" + commitmentRevision);
            JsonNode published = lerConteudo(checkpointDaOs(os, fato));
            List<Map<String, Object>> trabalhos = objectMapper.convertValue(published.path("trabalhoProposto"),
                    new TypeReference<>() { });
            if (trabalhos.isEmpty()) throw new MensagemInvalidaException("Checkpoint sem linhas aprovadas");
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("idCompromisso", commitmentId.toString());
            extra.put("revisaoCompromisso", commitmentRevision);
            extra.put("idReserva", reservationId.toString());
            extra.put("linhas", trabalhos);
            atualizar(checkpointRepository.findBySagaId(sagaId).orElseThrow(),
                    StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "PREPARACAO_SOLICITADA", extra);
            Map<String, Object> f4Payload = new LinkedHashMap<>();
            f4Payload.put("idReserva", reservationId.toString());
            f4Payload.put("idOrcamento", orcamentoId);
            f4Payload.put("revisaoOrcamento", revisaoOrcamento);
            f4Payload.put("linhas", trabalhos);
            comando(DestinoSagaEnum.EXECUTION_COMMANDS.getFila(), "execution.commitment.prepare.v1", os, sagaId,
                    fato, "reservation:" + reservationId + ":" + commitmentRevision, f4Payload,
                    "commitment", commitmentId, (long) commitmentRevision);
        } else {
            payload.put("servicoIds", servicoIds(os));
            comando(DestinoSagaEnum.EXECUTION_COMMANDS.getFila(), "execution.commitment.prepare.v1", os, sagaId, fato,
                    "compromisso-" + chave, payload);
        }
    }

    private void compromissoPreparado(OrdemServico os, EnvelopeFato fato) {
        SagaCheckpointEntity checkpoint = checkpointObrigatorio(os, fato);
        if (fato.osId() == null) {
            atualizar(checkpoint, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "PREPARADO", null);
            return;
        }
        ObjectNode esperado = lerConteudo(checkpoint);
        String resultado = texto(fato.payload(), "resultado");
        if (!esperado.path("idCompromisso").asText("").equals(texto(fato.payload(), "idCompromisso"))
                || esperado.path("revisaoCompromisso").asInt(0)
                != fato.payload().path("revisaoCompromisso").asInt(0)
                || !esperado.path("idReserva").asText("").equals(texto(fato.payload(), "idReserva"))) {
            throw new MensagemInvalidaException("Resultado de preparacao nao corresponde ao compromisso aguardado");
        }
        if ("PREPARED".equals(resultado)) {
            Map<String, Object> extra = Map.of("reservationStatus", "RESERVED");
            atualizar(checkpoint, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "PREPARADO", extra);
        } else if ("REJECTED".equals(resultado)) {
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("reservationStatus", "REJECTED");
            String codigoMotivo = texto(fato.payload(), "codigoMotivo");
            if (!codigoMotivo.isBlank()) extra.put("codigoMotivo", codigoMotivo);
            atualizar(checkpoint, StatusSagaEnum.CONFLITO.getValor(), "PREPARACAO_REJEITADA", extra);
        } else {
            throw new MensagemInvalidaException("Resultado de preparacao desconhecido: " + resultado);
        }
    }

    private void trabalhoIniciado(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        SagaCheckpointEntity checkpoint = null;
        if (fato.osId() != null) {
            checkpoint = checkpointObrigatorio(os, fato);
            ObjectNode esperado = lerConteudo(checkpoint);
            if (!"PREPARADO".equals(checkpoint.getStep())
                    || !esperado.path("idCompromisso").asText("").equals(texto(fato.payload(), "idCompromisso"))
                    || esperado.path("revisaoCompromisso").asInt(0)
                    != fato.payload().path("revisaoCompromisso").asInt(0)) {
                throw new IllegalStateException("Inicio fisico recebido antes da reserva correspondente");
            }
        }
        StatusOrdemServico status = os.getStatus();
        if (status == StatusOrdemServico.AGUARDANDO_EXECUCAO) {
            os.iniciarExecucao(agora);
        } else if (rank(status) < 4) {
            throw new IllegalStateException("Início de trabalho antes da aprovação; aguardar reentrega");
        }
        if (checkpoint == null) checkpoint = checkpointObrigatorio(os, fato);
        atualizar(checkpoint, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "TRABALHO_INICIADO", null);
    }

    private void compromissoConcluido(OrdemServico os, EnvelopeFato fato) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("evidencias", paraMapa(fato.payload()));
        atualizar(checkpointObrigatorio(os, fato), StatusSagaEnum.CONCLUIDA.getValor(), "CONCLUIDO", extra);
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
        criarCheckpoint(sagaId, os.getId(), TIPO_ADICIONAL, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(),
                "ORCAMENTO_ADICIONAL_SOLICITADO", conteudo);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tipoOrcamento", "ADICIONAL");
        payload.put("ordemServicoId", os.getId());
        payload.put("numeroOs", os.getNumeroOs());
        payload.put("additionalRequestId", requestId);
        payload.put("proposta", paraMapa(fato.payload()));
        comando(DestinoSagaEnum.BILLING_COMMANDS.getFila(), "billing.additional-quote.publish.v1", os, sagaId, fato,
                "orcamento-adicional-" + requestId, payload);
    }

    private void adicionalDisponivel(OrdemServico os, EnvelopeFato fato) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("orcamentoId", texto(fato.payload(), "orcamentoId"));
        extra.put("versao", texto(fato.payload(), "versao"));
        atualizar(checkpointObrigatorio(os, fato), StatusSagaEnum.AGUARDANDO_DECISAO_HUMANA.getValor(),
                "AGUARDANDO_DECISAO_HUMANA", extra);
    }

    private void decisaoAdicional(OrdemServico os, EnvelopeFato fato) {
        SagaCheckpointEntity checkpoint = checkpointObrigatorio(os, fato);
        if (!TIPO_ADICIONAL.equals(checkpoint.getTipoSaga())) {
            throw new MensagemInvalidaException("Decisão adicional para checkpoint de outro tipo");
        }
        if (StatusSagaEnum.APROVADO.getValor().equals(checkpoint.getStatus()) || StatusSagaEnum.RECUSADO.getValor().equals(checkpoint.getStatus())) return;

        String decisao = texto(fato.payload(), "decisao");
        if ("APPROVE".equalsIgnoreCase(decisao)) {
            validarPayloadOrigemCompromisso(fato, fato.payload(), false);
            atualizar(checkpoint, StatusSagaEnum.APROVADO.getValor(), "DECISAO_APROVADA", null);
            String requestId = texto(lerConteudo(checkpoint), "additionalRequestId");
            iniciarCompromisso(os, fato, "ADICIONAL", "adicional:" + requestId, fato.payload());
        } else if ("REJECT".equalsIgnoreCase(decisao)) {
            atualizar(checkpoint, StatusSagaEnum.RECUSADO.getValor(), "DECISAO_RECUSADA", null);
            avaliarFechamento(os, fato);
        } else {
            throw new MensagemInvalidaException("Decisão de adicional desconhecida: " + decisao);
        }
    }

    private void validarPayloadOrigemCompromisso(EnvelopeFato fato, JsonNode origem, boolean principal) {
        if (origem == null || !origem.isObject()) {
            throw new MensagemInvalidaException("Payload de origem ausente ou inválido para aprovação do orçamento");
        }

        boolean contratoComIdentidade = fato.osId() != null;
        String campoOrcamento = contratoComIdentidade ? "idOrcamento" : "orcamentoId";
        if (!contratoComIdentidade && !principal) return;

        String idOrcamento = texto(origem, campoOrcamento);
        if (idOrcamento.isBlank()) {
            throw new MensagemInvalidaException("Payload de origem sem " + campoOrcamento);
        }
        inteiroPositivo(origem, contratoComIdentidade ? "revisaoOrcamento" : "versao");

        if (contratoComIdentidade) {
            uuidObrigatorio(origem, campoOrcamento);
            uuidObrigatorio(origem, "idCompromisso");
            inteiroPositivo(origem, "revisaoCompromisso");
        }
    }

    private UUID uuidObrigatorio(JsonNode origem, String campo) {
        String valor = texto(origem, campo);
        if (valor.isBlank()) throw new MensagemInvalidaException("Payload de origem sem " + campo);
        try {
            return UUID.fromString(valor);
        } catch (IllegalArgumentException exception) {
            throw new MensagemInvalidaException("Payload de origem com UUID inválido em " + campo, exception);
        }
    }

    private int inteiroPositivo(JsonNode origem, String campo) {
        JsonNode valor = origem.path(campo);
        int resultado;
        if (valor.isIntegralNumber() && valor.canConvertToInt()) {
            resultado = valor.intValue();
        } else if (valor.isTextual()) {
            try {
                resultado = Integer.parseInt(valor.textValue());
            } catch (NumberFormatException exception) {
                throw new MensagemInvalidaException("Payload de origem com inteiro inválido em " + campo, exception);
            }
        } else {
            throw new MensagemInvalidaException("Payload de origem sem inteiro válido em " + campo);
        }
        if (resultado < 1) throw new MensagemInvalidaException("Payload de origem com " + campo + " não positivo");
        return resultado;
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
                || compromissos.stream().anyMatch(c -> !StatusSagaEnum.CONCLUIDA.getValor().equals(c.getStatus()))) return;
        List<SagaCheckpointEntity> adicionais =
                checkpointRepository.findByOrdemServicoIdAndTipoSaga(os.getId(), TIPO_ADICIONAL);
        if (adicionais.stream().anyMatch(a -> StatusSagaEnum.AGUARDANDO_RESULTADO.getValor().equals(a.getStatus())
                || StatusSagaEnum.AGUARDANDO_DECISAO_HUMANA.getValor().equals(a.getStatus()))) return;

        SagaCheckpointEntity fechamento = checkpointRepository
                .findByOrdemServicoIdAndTipoSaga(os.getId(), TIPO_FECHAMENTO_OS).stream().findFirst().orElse(null);
        if (fechamento != null && !StatusSagaEnum.CONFLITO.getValor().equals(fechamento.getStatus())) return;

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
            fechamento = criarCheckpoint(sagaId, os.getId(), TIPO_FECHAMENTO_OS, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(),
                    "FECHAMENTO_SOLICITADO", extra);
        } else {
            atualizar(fechamento, StatusSagaEnum.AGUARDANDO_RESULTADO.getValor(), "FECHAMENTO_SOLICITADO", extra);
        }
        fechamento.setFechamentoId(closureId);
        checkpointRepository.save(fechamento);
        comando(DestinoSagaEnum.BILLING_COMMANDS.getFila(), "billing.closure.freeze.v1", os, sagaId, fato,
                "fechamento-" + closureId, payload);
    }

    private void fechamentoConfirmado(OrdemServico os, EnvelopeFato fato, LocalDateTime agora) {
        SagaCheckpointEntity checkpoint = checkpointObrigatorio(os, fato);
        if (fechamentoAntigo(checkpoint, fato)) return;
        if (rank(os.getStatus()) < 6) os.finalizarFechamentoComercial(agora);
        atualizar(checkpoint, StatusSagaEnum.CONFIRMADO.getValor(), "FECHAMENTO_CONFIRMADO", null);
    }

    private void fechamentoResultado(OrdemServico os, EnvelopeFato fato, String status, String etapa) {
        SagaCheckpointEntity checkpoint = checkpointObrigatorio(os, fato);
        if (fechamentoAntigo(checkpoint, fato) || StatusSagaEnum.CONFIRMADO.getValor().equals(checkpoint.getStatus())) return;
        atualizar(checkpoint, status, etapa, null);
    }

    /** Resultado de um closureId diferente do atual do checkpoint é resposta atrasada e é ignorado. */
    private boolean fechamentoAntigo(SagaCheckpointEntity checkpoint, EnvelopeFato fato) {
        String closureId = texto(fato.payload(), "closureId");
        return !closureId.isBlank() && checkpoint.getFechamentoId() != null
                && !closureId.equals(checkpoint.getFechamentoId().toString());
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
        c.setPayloadJson(json(conteudo));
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
            c.setPayloadJson(atual.toString());
        }
        checkpointRepository.save(c);
    }

    private ObjectNode lerConteudo(SagaCheckpointEntity c) {
        try {
            if (c.getPayloadJson() == null || c.getPayloadJson().isBlank()) return objectMapper.createObjectNode();
            return (ObjectNode) objectMapper.readTree(c.getPayloadJson());
        } catch (JsonProcessingException | ClassCastException exception) {
            throw new IllegalStateException("Conteúdo de checkpoint inválido: " + c.getSagaId(), exception);
        }
    }

    private void comando(String destino, String tipo, OrdemServico os, UUID sagaId, EnvelopeFato causa,
                         String chave, Map<String, Object> payload) {
        comando(destino, tipo, os, sagaId, causa, chave, payload, null, null, null);
    }

    private void comando(String destino, String tipo, OrdemServico os, UUID sagaId, EnvelopeFato causa,
                         String chave, Map<String, Object> payload, String tipoAgregado, UUID idAgregado,
                         Long versaoAgregado) {
        outboxWriter.enfileirar(new OutboxWriter.Comando(destino, tipo, os.getId(), sagaId,
                causa.correlationId(), causa.mensagemId(), chave, payload, causa.osId(), causa.filialId(),
                tipoAgregado, idAgregado, versaoAgregado));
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
