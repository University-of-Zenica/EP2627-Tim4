package com.example.bhpay.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Service
public class PayPalSandboxService {

    private final RestClient restClient;
    private final String clientId;
    private final String clientSecret;
    private final String appBaseUrl;

    public record PayPalOrderResponse(String paypalOrderId, String approvalUrl, String status) {}
    public record PayPalCaptureResponse(String paypalOrderId, String captureId, String status) {}

    public PayPalSandboxService(
            @Value("${paypal.base-url:https://api-m.sandbox.paypal.com}") String paypalBaseUrl,
            @Value("${paypal.client-id:}") String clientId,
            @Value("${paypal.client-secret:}") String clientSecret,
            @Value("${app.base-url:http://localhost:8080}") String appBaseUrl) {

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(10));
        requestFactory.setReadTimeout(Duration.ofSeconds(15));

        this.restClient = RestClient.builder()
                .baseUrl(paypalBaseUrl)
                .requestFactory(requestFactory)
                .build();
        this.clientId = clientId != null ? clientId.trim() : "";
        this.clientSecret = clientSecret != null ? clientSecret.trim() : "";
        this.appBaseUrl = appBaseUrl;
    }

    public boolean isConfigured() {
        return !clientId.isEmpty() && !clientSecret.isEmpty();
    }

    @SuppressWarnings("unchecked")
    public String fetchAccessToken() {
        if (!isConfigured()) {
            throw new IllegalStateException("PayPal Sandbox API ključevi nisu konfigurisani u Environment Variables (PAYPAL_CLIENT_ID / PAYPAL_CLIENT_SECRET).");
        }

        String basicAuth = Base64.getEncoder()
                .encodeToString((clientId + ":" + clientSecret).getBytes(StandardCharsets.UTF_8));

        try {
            Map<String, Object> response = restClient.post()
                    .uri("/v1/oauth2/token")
                    .header(HttpHeaders.AUTHORIZATION, "Basic " + basicAuth)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body("grant_type=client_credentials")
                    .retrieve()
                    .body(Map.class);

            if (response == null || !response.containsKey("access_token")) {
                throw new IllegalStateException("PayPal nije vratio access_token.");
            }
            return response.get("access_token").toString();
        } catch (RestClientException e) {
            throw new IllegalStateException("Greška pri povezivanju sa PayPal Sandbox servisom (provjerite internet vezu ili API ključeve): " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    public PayPalOrderResponse createSandboxOrder(String txReference, String idempotencyKey, BigDecimal amountEur, String description) {
        String accessToken = fetchAccessToken();
        String formattedAmount = amountEur.setScale(2, RoundingMode.HALF_UP).toPlainString();

        Map<String, Object> payload = Map.of(
                "intent", "CAPTURE",
                "purchase_units", List.of(Map.of(
                        "reference_id", txReference,
                        "description", description != null ? description : "BHPay narudžba " + txReference,
                        "amount", Map.of(
                                "currency_code", "EUR",
                                "value", formattedAmount
                        )
                )),
                "application_context", Map.of(
                        "brand_name", "BHPay Trgovina",
                        "user_action", "PAY_NOW",
                        "return_url", appBaseUrl + "/gateway/paypal/capture?txRef=" + txReference,
                        "cancel_url", appBaseUrl + "/gateway/paypal/cancel?txRef=" + txReference
                )
        );

        try {
            Map<String, Object> response = restClient.post()
                    .uri("/v2/checkout/orders")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .header("PayPal-Request-Id", idempotencyKey != null ? idempotencyKey : txReference)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(Map.class);

            if (response == null || !response.containsKey("id")) {
                throw new IllegalStateException("PayPal Sandbox nije kreirao narudžbu.");
            }

            String paypalOrderId = response.get("id").toString();
            String status = String.valueOf(response.getOrDefault("status", "CREATED"));
            String approvalUrl = null;

            Object linksObj = response.get("links");
            if (linksObj instanceof List<?> links) {
                for (Object item : links) {
                    if (item instanceof Map<?, ?> linkMap) {
                        if ("approve".equals(linkMap.get("rel"))) {
                            approvalUrl = String.valueOf(linkMap.get("href"));
                            break;
                        }
                    }
                }
            }

            if (approvalUrl == null || approvalUrl.isBlank()) {
                throw new IllegalStateException("PayPal nije vratio link za potvrdu plaćanja (approve URL).");
            }

            return new PayPalOrderResponse(paypalOrderId, approvalUrl, status);
        } catch (RestClientException e) {
            throw new IllegalStateException("PayPal Sandbox zahtjev za kreiranje narudžbe nije uspio (mogući timeout ili prekid veze): " + e.getMessage(), e);
        }
    }

    @SuppressWarnings("unchecked")
    public PayPalCaptureResponse captureSandboxOrder(String paypalOrderId, String idempotencyKey) {
        String accessToken = fetchAccessToken();

        try {
            Map<String, Object> response = restClient.post()
                    .uri("/v2/checkout/orders/{id}/capture", paypalOrderId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .header("PayPal-Request-Id", (idempotencyKey != null ? idempotencyKey : paypalOrderId) + "-capture")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body("{}")
                    .retrieve()
                    .body(Map.class);

            if (response == null) {
                throw new IllegalStateException("Prazan odgovor od PayPal Sandbox capture servisa.");
            }

            String status = String.valueOf(response.getOrDefault("status", "UNKNOWN"));
            String captureId = paypalOrderId;

            Object purchaseUnitsObj = response.get("purchase_units");
            if (purchaseUnitsObj instanceof List<?> units && !units.isEmpty() && units.get(0) instanceof Map<?, ?> unitMap) {
                Object paymentsObj = unitMap.get("payments");
                if (paymentsObj instanceof Map<?, ?> paymentsMap) {
                    Object capturesObj = paymentsMap.get("captures");
                    if (capturesObj instanceof List<?> captures && !captures.isEmpty() && captures.get(0) instanceof Map<?, ?> capMap) {
                        if (capMap.get("id") != null) {
                            captureId = capMap.get("id").toString();
                        }
                    }
                }
            }

            return new PayPalCaptureResponse(paypalOrderId, captureId, status);
        } catch (RestClientException e) {
            throw new IllegalStateException("PayPal Sandbox potvrda naplate (capture) nije uspjela: " + e.getMessage(), e);
        }
    }
}