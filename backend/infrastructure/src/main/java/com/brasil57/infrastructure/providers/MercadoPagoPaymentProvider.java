package com.brasil57.infrastructure.providers;

import com.brasil57.application.PaymentProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class MercadoPagoPaymentProvider implements PaymentProvider {
    private static final String API_BASE = "https://api.mercadopago.com";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String accessToken;
    private final String webhookSecret;
    private final URI siteUrl;

    public MercadoPagoPaymentProvider(
            RestClient restClient,
            ObjectMapper objectMapper,
            String accessToken,
            String webhookSecret,
            URI siteUrl) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.accessToken = accessToken;
        this.webhookSecret = webhookSecret;
        this.siteUrl = siteUrl;
    }

    @Override
    public PaymentPreference createPreference(UUID orderId, String buyerEmail, List<PaymentItem> items, BigDecimal shippingPrice) {
        if (items == null || items.isEmpty() || shippingPrice == null || shippingPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Pedido inválido.");
        }
        List<Map<String, Object>> paymentItems = new ArrayList<>();
        for (PaymentItem item : items) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", item.sku());
            m.put("title", item.name());
            m.put("quantity", item.quantity());
            m.put("currency_id", "BRL");
            m.put("unit_price", item.unitPrice());
            paymentItems.add(m);
        }
        if (shippingPrice.compareTo(BigDecimal.ZERO) > 0) {
            Map<String, Object> ship = new LinkedHashMap<>();
            ship.put("id", "SHIPPING");
            ship.put("title", "Frete");
            ship.put("quantity", 1);
            ship.put("currency_id", "BRL");
            ship.put("unit_price", shippingPrice);
            paymentItems.add(ship);
        }
        String returnUrl = siteUrl.resolve("/pedido/retorno").toString();
        String notificationUrl = siteUrl.resolve("/api/v1/payments/mercado-pago/webhooks").toString();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("items", paymentItems);
        payload.put("external_reference", orderId.toString());
        payload.put("payer", Map.of("email", buyerEmail));
        payload.put("back_urls", Map.of("success", returnUrl, "failure", returnUrl, "pending", returnUrl));
        payload.put("notification_url", notificationUrl);

        String responseBody = sendPost(API_BASE + "/checkout/preferences", payload, "Falha ao criar preferência");
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String id = root.path("id").asText("");
            String urlText = root.path("init_point").asText("");
            if (id.isBlank() || urlText.isBlank()) {
                throw new InvalidProviderResponseException("Resposta de pagamento inválida.");
            }
            URI url = URI.create(urlText);
            String host = url.getHost();
            if (!"https".equalsIgnoreCase(url.getScheme())
                    || host == null
                    || !(host.equalsIgnoreCase("mercadopago.com.br")
                    || host.toLowerCase().endsWith(".mercadopago.com.br"))) {
                throw new InvalidProviderResponseException("Resposta de pagamento inválida.");
            }
            return new PaymentPreference(id, url);
        } catch (InvalidProviderResponseException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidProviderResponseException("Resposta de pagamento inválida.", ex);
        }
    }

    @Override
    public PaymentResult getPayment(String paymentId) {
        if (paymentId == null || paymentId.isEmpty() || paymentId.length() > 30 || !paymentId.chars().allMatch(c -> c >= '0' && c <= '9')) {
            throw new IllegalArgumentException("Identificador de pagamento inválido.");
        }
        String responseBody = sendGet(API_BASE + "/v1/payments/" + paymentId, "Falha ao consultar pagamento");
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode amountNode = root.get("transaction_amount");
            if (amountNode == null || amountNode.isNull()) {
                throw new InvalidProviderResponseException("Valor de pagamento inválido.");
            }
            BigDecimal amount = new BigDecimal(amountNode.asText());
            String externalRef = root.path("external_reference").asText("");
            String currency = root.path("currency_id").asText("");
            String status = root.path("status").asText("");
            return new PaymentResult(paymentId, externalRef, amount, currency, status);
        } catch (InvalidProviderResponseException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new InvalidProviderResponseException("Valor de pagamento inválido.", ex);
        }
    }

    @Override
    public boolean verifyWebhook(String signature, String requestId, String paymentId) {
        if (signature == null || requestId == null || requestId.isBlank()
                || paymentId == null || paymentId.isEmpty() || paymentId.length() > 30
                || !paymentId.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return false;
        }
        Map<String, String> fields = new HashMap<>();
        for (String part : signature.split(",")) {
            String trimmed = part.trim();
            String[] pair = trimmed.split("=", 2);
            if (pair.length != 2 || fields.containsKey(pair[0])) {
                return false;
            }
            fields.put(pair[0], pair[1]);
        }
        String timestamp = fields.get("ts");
        String received = fields.get("v1");
        if (timestamp == null || received == null || received.length() != 64) {
            return false;
        }
        String manifest = "id:" + paymentId + ";request-id:" + requestId + ";ts:" + timestamp + ";";
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] computed = mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8));
            byte[] expected = HexFormat.of().parseHex(received);
            return MessageDigest.isEqual(computed, expected);
        } catch (Exception ex) {
            return false;
        }
    }

    private String sendPost(String url, Object body, String errorPrefix) {
        try {
            ResponseEntity<String> response = restClient.post()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(String.class);
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new ExternalProviderException(errorPrefix + " (" + response.getStatusCode().value() + ").");
            }
            return response.getBody() == null ? "" : response.getBody();
        } catch (ResourceAccessException ex) {
            boolean isTimeout = ex.getCause() instanceof SocketTimeoutException || ex.getCause() instanceof HttpTimeoutException;
            throw new ExternalProviderException(errorPrefix, ex, isTimeout);
        } catch (RestClientException ex) {
            throw new ExternalProviderException(errorPrefix, ex, false);
        }
    }

    private String sendGet(String url, String errorPrefix) {
        try {
            ResponseEntity<String> response = restClient.get()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                    .retrieve()
                    .toEntity(String.class);
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new ExternalProviderException(errorPrefix + " (" + response.getStatusCode().value() + ").");
            }
            return response.getBody() == null ? "" : response.getBody();
        } catch (ResourceAccessException ex) {
            boolean isTimeout = ex.getCause() instanceof SocketTimeoutException || ex.getCause() instanceof HttpTimeoutException;
            throw new ExternalProviderException(errorPrefix, ex, isTimeout);
        } catch (RestClientException ex) {
            throw new ExternalProviderException(errorPrefix, ex, false);
        }
    }
}
