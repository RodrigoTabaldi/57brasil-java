package com.brasil57.infrastructure.providers;

import com.brasil57.application.ShippingProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class MelhorEnvioShippingProvider implements ShippingProvider {
    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");
    private static final Pattern DECIMAL_PATTERN = Pattern.compile("^\\d+(?:\\.\\d+)?$");

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String token;
    private final String originCep;
    private final String userAgent;
    private final boolean sandbox;

    public MelhorEnvioShippingProvider(
            RestClient restClient,
            ObjectMapper objectMapper,
            String token,
            String originCep,
            String userAgent,
            boolean sandbox) {
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.token = token;
        this.originCep = originCep;
        this.userAgent = userAgent;
        this.sandbox = sandbox;
    }

    @Override
    public List<ShippingOption> quote(String destinationCep, List<ShippingProduct> products) {
        String url = sandbox
                ? "https://sandbox.melhorenvio.com.br/api/v2/me/shipment/calculate"
                : "https://www.melhorenvio.com.br/api/v2/me/shipment/calculate";

        List<Map<String, Object>> productList = products.stream().map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.sku());
            m.put("width", p.widthCm());
            m.put("height", p.heightCm());
            m.put("length", p.lengthCm());
            m.put("weight", p.weightKg());
            m.put("insurance_value", p.unitPrice());
            m.put("quantity", p.quantity());
            return m;
        }).toList();

        Map<String, Object> body = Map.of(
                "from", Map.of("postal_code", originCep),
                "to", Map.of("postal_code", destinationCep),
                "products", productList
        );

        String responseBody;
        try {
            ResponseEntity<String> response = restClient.post()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .header(HttpHeaders.USER_AGENT, userAgent)
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(String.class);
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new ExternalProviderException("Falha na cotação do frete (" + response.getStatusCode().value() + ").");
            }
            responseBody = response.getBody();
        } catch (ResourceAccessException ex) {
            boolean isTimeout = ex.getCause() instanceof SocketTimeoutException || ex.getCause() instanceof HttpTimeoutException;
            throw new ExternalProviderException("Serviço de frete indisponível.", ex, isTimeout);
        } catch (RestClientException ex) {
            throw new ExternalProviderException("Falha na cotação do frete.", ex, false);
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(responseBody == null ? "" : responseBody);
        } catch (Exception ex) {
            throw new InvalidProviderResponseException("Resposta de frete inválida.", ex);
        }
        if (root == null || !root.isArray()) {
            throw new InvalidProviderResponseException("Resposta de frete inválida.");
        }

        List<ShippingOption> options = new ArrayList<>();
        for (JsonNode item : root) {
            if (!item.isObject()) continue;
            JsonNode errorNode = item.get("error");
            if (errorNode != null && !errorNode.isNull() && !(errorNode.isBoolean() && !errorNode.asBoolean())) {
                continue;
            }
            JsonNode idNode = item.get("id");
            JsonNode nameNode = item.get("name");
            JsonNode priceNode = item.get("custom_price");
            JsonNode daysNode = item.get("custom_delivery_time");
            if (idNode == null || !(idNode.isTextual() || idNode.isNumber())) continue;
            if (nameNode == null || !nameNode.isTextual()) continue;
            if (priceNode == null || !(priceNode.isTextual() || priceNode.isNumber())) continue;
            if (daysNode == null || !daysNode.isIntegralNumber()) continue;

            String priceText = priceNode.isTextual() ? priceNode.asText() : priceNode.asText();
            if (!DECIMAL_PATTERN.matcher(priceText).matches()) continue;
            BigDecimal value;
            try {
                value = new BigDecimal(priceText);
            } catch (NumberFormatException ex) {
                continue;
            }
            if (value.compareTo(BigDecimal.ZERO) < 0
                    || value.compareTo(MAX_PRICE) > 0
                    || value.setScale(2, RoundingMode.HALF_UP).compareTo(value) != 0) {
                continue;
            }
            int deliveryDays = daysNode.asInt();
            if (deliveryDays < 0) continue;
            String serviceId = idNode.isTextual() ? idNode.asText() : idNode.asText();
            String name = nameNode.asText();
            if (!serviceId.isBlank() && !name.isBlank()) {
                options.add(new ShippingOption(serviceId, name, value, deliveryDays));
            }
        }
        return options;
    }
}
