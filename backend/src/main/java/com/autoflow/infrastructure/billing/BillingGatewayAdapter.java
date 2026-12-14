package com.autoflow.infrastructure.billing;

import com.autoflow.application.gateway.BillingGateway;
import com.autoflow.application.exception.ApplicationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class BillingGatewayAdapter implements BillingGateway {
    private final RestClient restClient;
    private final boolean configured;

    public BillingGatewayAdapter(
            @Value("${app.billing.base-url:}") String billingBaseUrl,
            @Value("${app.billing.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${app.billing.read-timeout-ms:3000}") int readTimeoutMs) {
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
        if (!configured) return StatusPagamento.UNKNOWN;
        try {
            BillingStatusResponse response = restClient.get()
                    .uri("/billing/internal/v1/orders/{osId}/payment-status", ordemServicoId)
                    .retrieve()
                    .body(BillingStatusResponse.class);
            if (response == null || response.status() == null) return StatusPagamento.UNKNOWN;
            return switch (response.status().toUpperCase()) {
                case "SETTLED" -> StatusPagamento.SETTLED;
                case "OPEN" -> StatusPagamento.OPEN;
                case "PENDING" -> StatusPagamento.PENDING;
                case "NOT_CREATED" -> StatusPagamento.NOT_CREATED;
                default -> StatusPagamento.UNKNOWN;
            };
        } catch (RestClientException exception) {
            throw ApplicationException.serviceUnavailable(
                    "Estado financeiro desconhecido: Billing indisponível. A entrega permanece bloqueada.");
        }
    }

    private record BillingStatusResponse(String status) {}
}
