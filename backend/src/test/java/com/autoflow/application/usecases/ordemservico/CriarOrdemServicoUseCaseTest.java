package com.autoflow.application.usecases.ordemservico;

import com.autoflow.application.gateway.NumeroOrdemServicoGateway;
import com.autoflow.application.gateway.AberturaOsIdempotenciaGateway;
import com.autoflow.application.gateway.AtendimentoSagaGateway;
import com.autoflow.application.gateway.OrdemServicoGateway;
import com.autoflow.application.gateway.ServicoGateway;
import com.autoflow.application.input.ordemservico.CriarOrdemServicoCommand;
import com.autoflow.application.input.veiculo.VeiculoInput;
import com.autoflow.application.output.cliente.ClienteOutput;
import com.autoflow.domain.cliente.ClienteStatus;
import com.autoflow.application.output.ordemservico.acompanhamento.TokenAcompanhamentoOutput;
import com.autoflow.application.output.veiculo.VeiculoOutput;
import com.autoflow.application.port.in.cliente.BuscarClientePorCpfCnpjUseCase;
import com.autoflow.application.port.in.ordemservico.acompanhamento.EnviarLinkAcompanhamentoUseCase;
import com.autoflow.application.port.in.ordemservico.acompanhamento.GerarTokenAcompanhamentoUseCase;
import com.autoflow.application.port.in.veiculo.BuscarOuCadastrarVeiculoUseCase;
import com.autoflow.domain.ordemservico.OrdemServico;
import com.autoflow.domain.servico.Servico;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CriarOrdemServicoUseCaseTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-08-18T18:30:00Z"), ZoneOffset.UTC);

    @Mock BuscarClientePorCpfCnpjUseCase buscarCliente;
    @Mock BuscarOuCadastrarVeiculoUseCase buscarOuCadastrarVeiculo;
    @Mock ServicoGateway servicoGateway;
    @Mock OrdemServicoGateway ordemServicoGateway;
    @Mock RegistrarHistoricoStatusOsService registrarHistoricoStatusOs;
    @Mock GerarTokenAcompanhamentoUseCase gerarToken;
    @Mock EnviarLinkAcompanhamentoUseCase enviarLink;
    @Mock NumeroOrdemServicoGateway numeroOrdemServicoGateway;
    @Mock AtendimentoSagaGateway atendimentoSagaGateway;
    @Mock AberturaOsIdempotenciaGateway idempotenciaGateway;

    @Test
    void deveCriarOsComCommandNumeroEDataResolvidosForaDoDominio() {
        ClienteOutput cliente = ClienteOutput.builder()
                .id(1L).nome("Cliente").cpfCnpj("123").telefone("11999999999")
                .email("cliente@email.com").status(ClienteStatus.ATIVO).build();
        VeiculoOutput veiculo = new VeiculoOutput(2L, "ABC1D23", "Honda", "Civic", 2020, 1L);
        Servico servico = new Servico(10L, "Revisao", "Descricao", BigDecimal.TEN, true);

        when(buscarCliente.execute("123")).thenReturn(cliente);
        when(buscarOuCadastrarVeiculo.execute(eq(1L), any())).thenReturn(veiculo);
        when(servicoGateway.findById(10L)).thenReturn(Optional.of(servico));
        when(numeroOrdemServicoGateway.gerar()).thenReturn("OS-CONTROLADA");
        when(ordemServicoGateway.save(any())).thenAnswer(invocation -> {
            OrdemServico ordem = invocation.getArgument(0);
            ordem.setId(99L);
            return ordem;
        });
        when(gerarToken.execute(99L)).thenReturn(new TokenAcompanhamentoOutput("token", "hash"));

        var resultado = novoCasoDeUso().execute(new CriarOrdemServicoCommand(
                "123",
                new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"),
                java.util.List.of(10L)));

        assertEquals("OS-CONTROLADA", resultado.ordemServico().getNumeroOs());
        assertEquals(LocalDateTime.now(CLOCK), resultado.ordemServico().getDataAbertura());
        assertEquals("token", resultado.tokenAcompanhamento());
        verify(ordemServicoGateway).save(argThat(os -> os.getServicosSolicitados().size() == 1));
    }

    @Test
    void falhaAoEnviarLinkNaoCancelaCriacaoDaOrdemDeServico() {
        ClienteOutput cliente = ClienteOutput.builder()
                .id(1L).nome("Cliente").cpfCnpj("123").telefone("11999999999")
                .email("cliente@email.com").status(ClienteStatus.ATIVO).build();
        VeiculoOutput veiculo = new VeiculoOutput(2L, "ABC1D23", "Honda", "Civic", 2020, 1L);
        Servico servico = new Servico(10L, "Revisao", "Descricao", BigDecimal.TEN, true);
        when(buscarCliente.execute("123")).thenReturn(cliente);
        when(buscarOuCadastrarVeiculo.execute(eq(1L), any())).thenReturn(veiculo);
        when(servicoGateway.findById(10L)).thenReturn(Optional.of(servico));
        when(numeroOrdemServicoGateway.gerar()).thenReturn("OS-CONTROLADA");
        when(ordemServicoGateway.save(any())).thenAnswer(invocation -> {
            OrdemServico ordem = invocation.getArgument(0);
            ordem.setId(99L);
            return ordem;
        });
        when(gerarToken.execute(99L)).thenReturn(new TokenAcompanhamentoOutput("token", "hash"));
        doThrow(new IllegalStateException("falha sintetica de notificacao"))
                .when(enviarLink).execute(any(), eq("token"));

        var resultado = novoCasoDeUso().execute(new CriarOrdemServicoCommand(
                "123", new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"), java.util.List.of(10L)));

        assertEquals("OS-CONTROLADA", resultado.ordemServico().getNumeroOs());
        assertEquals("token", resultado.tokenAcompanhamento());
        verify(ordemServicoGateway).save(any());
    }

    @Test
    void rejeitaComandoSemVeiculoOuSemServicoSolicitado() {
        var useCase = novoCasoDeUso();

        assertThrows(IllegalArgumentException.class, () -> useCase.execute(null));
        assertThrows(IllegalArgumentException.class, () -> useCase.execute(
                new CriarOrdemServicoCommand("123", null, java.util.List.of(10L))));
        assertThrows(IllegalArgumentException.class, () -> useCase.execute(
                new CriarOrdemServicoCommand("123", new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"),
                        java.util.List.of())));
        assertThrows(IllegalArgumentException.class, () -> useCase.execute(
                new CriarOrdemServicoCommand("123", new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"),
                        java.util.Arrays.asList(10L, null))));

        verifyNoInteractions(buscarCliente, buscarOuCadastrarVeiculo, servicoGateway, ordemServicoGateway);
    }

    @Test
    void repeticaoComMesmaChaveEConteudoDevolveAOsExistenteSemNovosEfeitos() {
        var command = new CriarOrdemServicoCommand("123",
                new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"), java.util.List.of(10L), "chave-1");
        var primeira = capturarRegistroDaPrimeiraAbertura(command);
        OrdemServico existente = OrdemServico.criar(1L, "Cliente", "123", "c@e.com", "11",
                new com.autoflow.domain.veiculo.Veiculo(2L, "ABC1D23", "Honda", "Civic", 2020), "OS-1",
                LocalDateTime.now(CLOCK));
        existente.setId(99L);
        when(idempotenciaGateway.buscarChave("chave-1")).thenReturn(Optional.of(primeira));
        when(ordemServicoGateway.findById(99L)).thenReturn(Optional.of(existente));

        var resultado = novoCasoDeUso().execute(command);

        assertEquals(99L, resultado.ordemServico().getId());
        org.junit.jupiter.api.Assertions.assertNull(resultado.tokenAcompanhamento());
        verify(ordemServicoGateway, never()).save(any());
        verifyNoInteractions(atendimentoSagaGateway, gerarToken, enviarLink);
    }

    @Test
    void mesmaChaveComConteudoDiferenteEConflito() {
        var original = new CriarOrdemServicoCommand("123",
                new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"), java.util.List.of(10L), "chave-1");
        var registro = capturarRegistroDaPrimeiraAbertura(original);
        when(idempotenciaGateway.buscarChave("chave-1")).thenReturn(Optional.of(registro));

        var diferente = new CriarOrdemServicoCommand("123",
                new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"), java.util.List.of(10L, 11L), "chave-1");

        var excecao = assertThrows(com.autoflow.application.exception.ApplicationException.class,
                () -> novoCasoDeUso().execute(diferente));
        org.junit.jupiter.api.Assertions.assertTrue(excecao.getMessage().contains("chave-1"));
        verify(ordemServicoGateway, never()).save(any());
    }

    @Test
    void mesmaChaveEmOutraFilialEConflito() {
        var filialOriginal = java.util.UUID.randomUUID();
        var original = new CriarOrdemServicoCommand("123",
                new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"), java.util.List.of(10L), "chave-branch",
                filialOriginal);
        var registro = capturarRegistroDaPrimeiraAbertura(original);
        when(idempotenciaGateway.buscarChave("chave-branch")).thenReturn(Optional.of(registro));

        var diferente = new CriarOrdemServicoCommand("123",
                new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"), java.util.List.of(10L), "chave-branch",
                java.util.UUID.randomUUID());

        assertThrows(com.autoflow.application.exception.ApplicationException.class,
                () -> novoCasoDeUso().execute(diferente));
        verify(ordemServicoGateway, never()).save(any());
    }

    @Test
    void aberturaComChaveRegistraAIdempotenciaNaMesmaOperacao() {
        ClienteOutput cliente = ClienteOutput.builder()
                .id(1L).nome("Cliente").cpfCnpj("123").telefone("11999999999")
                .email("cliente@email.com").status(ClienteStatus.ATIVO).build();
        when(idempotenciaGateway.buscarChave("chave-2")).thenReturn(Optional.empty());
        when(buscarCliente.execute("123")).thenReturn(cliente);
        when(buscarOuCadastrarVeiculo.execute(eq(1L), any()))
                .thenReturn(new VeiculoOutput(2L, "ABC1D23", "Honda", "Civic", 2020, 1L));
        when(servicoGateway.findById(10L))
                .thenReturn(Optional.of(new Servico(10L, "Revisao", "Descricao", BigDecimal.TEN, true)));
        when(numeroOrdemServicoGateway.gerar()).thenReturn("OS-2");
        when(ordemServicoGateway.save(any())).thenAnswer(invocation -> {
            OrdemServico ordem = invocation.getArgument(0);
            ordem.setId(77L);
            return ordem;
        });
        when(gerarToken.execute(77L)).thenReturn(new TokenAcompanhamentoOutput("token", "hash"));

        novoCasoDeUso().execute(new CriarOrdemServicoCommand("123",
                new VeiculoInput("Honda", 2020, "ABC1D23", "Civic"), java.util.List.of(10L), "chave-2"));

        verify(idempotenciaGateway).registrar(eq("chave-2"), any(), eq(77L));
        verify(atendimentoSagaGateway).iniciarSagaDeDiagnostico(eq(77L), any(), isNull());
    }

    /** Obtém o hash que o caso de uso calcularia, executando uma abertura real contra os mocks. */
    private AberturaOsIdempotenciaGateway.RegistroAbertura capturarRegistroDaPrimeiraAbertura(
            CriarOrdemServicoCommand command) {
        AberturaOsIdempotenciaGateway gateway = mock(AberturaOsIdempotenciaGateway.class);
        when(gateway.buscarChave(any())).thenReturn(Optional.empty());
        ClienteOutput cliente = ClienteOutput.builder()
                .id(1L).nome("Cliente").cpfCnpj("123").telefone("11999999999").email("c@e.com").status(ClienteStatus.ATIVO).build();
        BuscarClientePorCpfCnpjUseCase clienteUc = mock(BuscarClientePorCpfCnpjUseCase.class);
        BuscarOuCadastrarVeiculoUseCase veiculoUc = mock(BuscarOuCadastrarVeiculoUseCase.class);
        ServicoGateway servicos = mock(ServicoGateway.class);
        OrdemServicoGateway ordens = mock(OrdemServicoGateway.class);
        GerarTokenAcompanhamentoUseCase token = mock(GerarTokenAcompanhamentoUseCase.class);
        NumeroOrdemServicoGateway numero = mock(NumeroOrdemServicoGateway.class);
        when(clienteUc.execute(any())).thenReturn(cliente);
        when(veiculoUc.execute(eq(1L), any())).thenReturn(new VeiculoOutput(2L, "ABC1D23", "Honda", "Civic", 2020, 1L));
        when(servicos.findById(any())).thenAnswer(i -> Optional.of(
                new Servico(i.getArgument(0), "S", "D", BigDecimal.TEN, true)));
        when(numero.gerar()).thenReturn("OS-X");
        when(ordens.save(any())).thenAnswer(i -> {
            OrdemServico ordem = i.getArgument(0);
            ordem.setId(99L);
            return ordem;
        });
        when(token.execute(99L)).thenReturn(new TokenAcompanhamentoOutput("t", "h"));
        new CriarOrdemServicoUseCaseImpl(clienteUc, veiculoUc, servicos, ordens,
                mock(RegistrarHistoricoStatusOsService.class), token, mock(EnviarLinkAcompanhamentoUseCase.class),
                numero, mock(AtendimentoSagaGateway.class), gateway, CLOCK).execute(command);
        var hash = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(gateway).registrar(eq(command.chaveIdempotencia()), hash.capture(), eq(99L));
        return new AberturaOsIdempotenciaGateway.RegistroAbertura(hash.getValue(), 99L);
    }

    private CriarOrdemServicoUseCaseImpl novoCasoDeUso() {
        return new CriarOrdemServicoUseCaseImpl(
                buscarCliente, buscarOuCadastrarVeiculo, servicoGateway, ordemServicoGateway,
                registrarHistoricoStatusOs, gerarToken, enviarLink, numeroOrdemServicoGateway,
                atendimentoSagaGateway, idempotenciaGateway, CLOCK);
    }
}
