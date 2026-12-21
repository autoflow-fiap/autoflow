package com.autoflow.infrastructure.billing;

import com.autoflow.application.gateway.BillingGateway;
import com.autoflow.application.exception.ApplicationException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

@Component
public class BillingGatewayAdapter implements BillingGateway {
    private final RestClient restClient;
    private final boolean configured;
    private final String serviceSecret;

    public BillingGatewayAdapter(String billingBaseUrl, int connectTimeoutMs, int readTimeoutMs) {
        this(billingBaseUrl, connectTimeoutMs, readTimeoutMs, "");
    }

    @Autowired
    public BillingGatewayAdapter(
            @Value("${app.billing.base-url:}") String billingBaseUrl,
            @Value("${app.billing.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${app.billing.read-timeout-ms:3000}") int readTimeoutMs,
            @Value("${app.internal-auth.secret:}") String serviceSecret) {
        this.serviceSecret = serviceSecret == null ? "" : serviceSecret;
        this.configured = billingBaseUrl != null && !billingBaseUrl.isBlank();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeoutMs);
        requestFactory.setReadTimeout(readTimeoutMs);
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .baseUrl(configured ? billingBaseUrl : "http://unconfigured-billing.invalid")
                .build();
    }

    @Override
    public StatusPagamento consultarStatus(Long ordemServicoId) {
        if (!configured) return StatusPagamento.DESCONHECIDO;
        try {
            BillingStatusResponse response = restClient.get()
                    .uri("/billing/internal/v1/ordens-servico/{osId}/situacao-pagamento", ordemServicoId)
                    .headers(headers -> {
                        if (serviceSecret.getBytes(StandardCharsets.UTF_8).length >= 32) {
                            headers.setBearerAuth(credencialDeServico());
                        }
                    })
                    .retrieve()
                    .body(BillingStatusResponse.class);
            if (response == null || response.status() == null) return StatusPagamento.DESCONHECIDO;
            return switch (response.status().toUpperCase()) {
                case "CONCLUIDO" -> StatusPagamento.CONCLUIDO;
                case "ABERTO" -> StatusPagamento.ABERTO;
                case "PENDENTE" -> StatusPagamento.PENDENTE;
                case "NAO_CRIADO" -> StatusPagamento.NAO_CRIADO;
                default -> StatusPagamento.DESCONHECIDO;
            };
        } catch (RestClientException exception) {
            throw ApplicationException.serviceUnavailable(
                    "Status financeiro desconhecido: Billing indisponível. A entrega permanece bloqueada.");
        }
    }

    /** Credencial curta de workload, com audiência e escopo restritos ao Billing. */
    private String credencialDeServico() {
        Instant agora = Instant.now();
        return Jwts.builder()
                .issuer("autoflow-atendimento")
                .subject("autoflow-atendimento")
                .audience().add("autoflow-billing").and()
                .claim("scope", "billing.internal")
                .issuedAt(Date.from(agora))
                .expiration(Date.from(agora.plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(serviceSecret.getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();
    }

    private record BillingStatusResponse(String status) {}
}
