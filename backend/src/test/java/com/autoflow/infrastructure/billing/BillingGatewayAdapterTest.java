package com.autoflow.infrastructure.billing;

import com.autoflow.application.exception.ApplicationException;
import com.autoflow.application.gateway.BillingGateway;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class BillingGatewayAdapterTest {

    private HttpServer server;

    @AfterEach
    void parar() {
        if (server != null) server.stop(0);
    }

    @Test
    void semUrlConfiguradaNaoSimulaSucesso() {
        var adapter = new BillingGatewayAdapter("", 500, 500);

        assertEquals(BillingGateway.StatusPagamento.DESCONHECIDO, adapter.consultarStatus(1L));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void urlAusenteOuBrancaNaoSimulaSucesso(String billingBaseUrl) {
        var adapter = new BillingGatewayAdapter(billingBaseUrl, 500, 500);

        assertEquals(BillingGateway.StatusPagamento.DESCONHECIDO, adapter.consultarStatus(1L));
    }

    @Test
    void mapeiaOEstadoFinanceiroAutoritativo() throws Exception {
        iniciar(200, "{\"status\":\"CONCLUIDO\"}", 0);

        var adapter = new BillingGatewayAdapter(url(), 500, 1000);

        assertEquals(BillingGateway.StatusPagamento.CONCLUIDO, adapter.consultarStatus(1L));
    }

    @ParameterizedTest
    @CsvSource({
            "ABERTO, ABERTO",
            "PENDENTE, PENDENTE",
            "NAO_CRIADO, NAO_CRIADO",
            "OUTRO_ESTADO, DESCONHECIDO"
    })
    void mapeiaOsDemaisEstadosFinanceiros(String status, String statusEsperado) throws Exception {
        iniciar(200, "{\"status\":\"" + status + "\"}", 0);
        var adapter = new BillingGatewayAdapter(url(), 500, 1000);

        assertEquals(BillingGateway.StatusPagamento.valueOf(statusEsperado), adapter.consultarStatus(1L));
    }

    @Test
    void respostaNulaRetornaStatusDesconhecido() throws Exception {
        iniciar(200, "null", 0);
        var adapter = new BillingGatewayAdapter(url(), 500, 1000);

        assertEquals(BillingGateway.StatusPagamento.DESCONHECIDO, adapter.consultarStatus(1L));
    }

    @Test
    void statusNuloRetornaStatusDesconhecido() throws Exception {
        iniciar(200, "{}", 0);
        var adapter = new BillingGatewayAdapter(url(), 500, 1000);

        assertEquals(BillingGateway.StatusPagamento.DESCONHECIDO, adapter.consultarStatus(1L));
    }

    @Test
    void respostaEmTimeoutViraServicoIndisponivelEBloqueiaEmVezDeTravar() throws Exception {
        iniciar(200, "{\"status\":\"CONCLUIDO\"}", 1500);
        var adapter = new BillingGatewayAdapter(url(), 500, 200);

        long inicio = System.currentTimeMillis();
        var erro = assertThrows(ApplicationException.class, () -> adapter.consultarStatus(1L));

        assertEquals(ApplicationException.ErrorType.SERVICE_UNAVAILABLE, erro.type());
        assertTrue(System.currentTimeMillis() - inicio < 1400, "deve respeitar o read timeout");
    }

    @Test
    void erro5xxDoBillingViraServicoIndisponivel() throws Exception {
        iniciar(503, "{}", 0);
        var adapter = new BillingGatewayAdapter(url(), 500, 1000);

        var erro = assertThrows(ApplicationException.class, () -> adapter.consultarStatus(1L));

        assertEquals(ApplicationException.ErrorType.SERVICE_UNAVAILABLE, erro.type());
    }

    @Test
    void enviaCredencialCurtaDeServicoComAudienciaEEscopo() throws Exception {
        var autorizacao = new java.util.concurrent.atomic.AtomicReference<String>();
        iniciar(200, "{\"status\":\"CONCLUIDO\"}", 0, autorizacao);
        String segredo = "segredo-interno-de-teste-com-32-bytes!";

        new BillingGatewayAdapter(url(), 500, 1000, segredo).consultarStatus(1L);

        String token = autorizacao.get().substring("Bearer ".length());
        var claims = io.jsonwebtoken.Jwts.parser().verifyWith(io.jsonwebtoken.security.Keys
                        .hmacShaKeyFor(segredo.getBytes(StandardCharsets.UTF_8)))
                .build().parseSignedClaims(token).getPayload();
        assertTrue(claims.getAudience().contains("autoflow-billing"));
        assertEquals("billing.internal", claims.get("scope", String.class));
        assertTrue(claims.getExpiration().getTime() - System.currentTimeMillis() <= 61_000);
    }

    @Test
    void semSegredoNaoEnviaCredencial() throws Exception {
        var autorizacao = new java.util.concurrent.atomic.AtomicReference<String>();
        iniciar(200, "{\"status\":\"CONCLUIDO\"}", 0, autorizacao);

        new BillingGatewayAdapter(url(), 500, 1000, "").consultarStatus(1L);

        assertNull(autorizacao.get());
    }

    private void iniciar(int status, String corpo, long atrasoMs) throws Exception {
        iniciar(status, corpo, atrasoMs, new java.util.concurrent.atomic.AtomicReference<>());
    }

    private void iniciar(int status, String corpo, long atrasoMs,
                         java.util.concurrent.atomic.AtomicReference<String> autorizacao) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try {
                autorizacao.set(exchange.getRequestHeaders().getFirst("Authorization"));
                Thread.sleep(atrasoMs);
                byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (Exception ignored) {
                // cliente pode ter encerrado a conexao por timeout
            } finally {
                exchange.close();
            }
        });
        server.start();
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
