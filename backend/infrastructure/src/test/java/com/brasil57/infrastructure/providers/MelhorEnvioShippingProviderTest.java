package com.brasil57.infrastructure.providers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServiceUnavailable;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.brasil57.application.ShippingProvider.ShippingOption;
import com.brasil57.application.ShippingProvider.ShippingProduct;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MelhorEnvioShippingProviderTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void usesRealCustomQuoteAndSendsCatalogMeasurements() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AtomicReference<String> capturedBody = new AtomicReference<>();

        server.expect(requestTo("https://sandbox.melhorenvio.com.br/api/v2/me/shipment/calculate"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
                .andExpect(req -> capturedBody.set(req.getBody().toString()))
                .andRespond(withSuccess(
                        "[{\"id\":1,\"name\":\"Expresso\",\"price\":\"25.00\",\"custom_price\":\"29.90\",\"delivery_time\":3,\"custom_delivery_time\":4}]",
                        MediaType.APPLICATION_JSON));

        MelhorEnvioShippingProvider provider = new MelhorEnvioShippingProvider(
                builder.build(), objectMapper, "test-token", "01001000", "57Brasil (teste@example.com)", true);
        List<ShippingOption> options = provider.quote("20040002", List.of(
                new ShippingProduct("SKU-1", bd("10"), bd("20"), bd("30"), bd("1.5"), bd("100"), 2)
        ));

        assertEquals(1, options.size());
        assertEquals(0, bd("29.90").compareTo(options.get(0).price()));
        assertEquals(4, options.get(0).deliveryDays());
        assertEquals("1", options.get(0).serviceId());
        assertTrue(capturedBody.get().contains("\"postal_code\":\"20040002\""));
        assertTrue(capturedBody.get().contains("\"weight\":1.5"));
        assertTrue(capturedBody.get().contains("\"quantity\":2"));
        server.verify();
    }

    @Test
    void ignoresMalformedOptionsWithoutDiscardingValidQuotes() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://sandbox.melhorenvio.com.br/api/v2/me/shipment/calculate"))
                .andRespond(withSuccess(
                        "[{\"id\":2,\"name\":null,\"custom_price\":\"10.00\",\"custom_delivery_time\":2},{\"id\":3,\"name\":\"Inválida\",\"custom_price\":\"10.00\",\"custom_delivery_time\":\"2\"},{\"id\":4,\"name\":\"Válida\",\"custom_price\":\"12.00\",\"custom_delivery_time\":3}]",
                        MediaType.APPLICATION_JSON));

        MelhorEnvioShippingProvider provider = new MelhorEnvioShippingProvider(
                builder.build(), objectMapper, "test-token", "01001000", "57Brasil (teste@example.com)", true);
        List<ShippingOption> options = provider.quote("20040002", List.of(
                new ShippingProduct("SKU", bd("1"), bd("1"), bd("1"), bd("1"), bd("10"), 1)
        ));
        assertEquals(1, options.size());
        assertEquals("4", options.get(0).serviceId());
    }

    @Test
    void rejectsErroredServicesAndInvalidMoneyValues() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://sandbox.melhorenvio.com.br/api/v2/me/shipment/calculate"))
                .andRespond(withSuccess(
                        "[{\"id\":1,\"name\":\"Indisponível\",\"error\":\"Serviço indisponível\",\"custom_price\":\"0.00\",\"custom_delivery_time\":0},{\"id\":2,\"name\":\"Inválido\",\"custom_price\":\"1,234\",\"custom_delivery_time\":1},{\"id\":3,\"name\":\"Inválido\",\"custom_price\":\"10.999\",\"custom_delivery_time\":1},{\"id\":4,\"name\":\"Disponível\",\"custom_price\":\"29.90\",\"custom_delivery_time\":4}]",
                        MediaType.APPLICATION_JSON));

        MelhorEnvioShippingProvider provider = new MelhorEnvioShippingProvider(
                builder.build(), objectMapper, "test-token", "01001000", "57Brasil (teste@example.com)", true);
        List<ShippingOption> options = provider.quote("20040002", List.of(
                new ShippingProduct("SKU", bd("1"), bd("1"), bd("1"), bd("1"), bd("10"), 1)
        ));
        assertEquals(1, options.size());
        assertEquals("4", options.get(0).serviceId());
    }

    @Test
    void sendsEachProductWithItsQuantityValueAndDimensions() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AtomicReference<String> capturedBody = new AtomicReference<>();
        server.expect(requestTo("https://sandbox.melhorenvio.com.br/api/v2/me/shipment/calculate"))
                .andExpect(req -> capturedBody.set(req.getBody().toString()))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        MelhorEnvioShippingProvider provider = new MelhorEnvioShippingProvider(
                builder.build(), objectMapper, "test-token", "01001000", "57Brasil (teste@example.com)", true);
        provider.quote("20040002", List.of(
                new ShippingProduct("A", bd("10"), bd("20"), bd("30"), bd("1.5"), bd("100"), 2),
                new ShippingProduct("B", bd("11"), bd("21"), bd("31"), bd("2"), bd("25"), 3)
        ));
        JsonNode items = objectMapper.readTree(capturedBody.get()).get("products");
        assertEquals(2, items.size());
        assertEquals(2, items.get(0).get("quantity").asInt());
        assertEquals(0, bd("100").compareTo(items.get(0).get("insurance_value").decimalValue()));
        assertEquals(3, items.get(1).get("quantity").asInt());
        assertEquals(0, bd("25").compareTo(items.get(1).get("insurance_value").decimalValue()));
        assertEquals(0, bd("31").compareTo(items.get(1).get("length").decimalValue()));
        assertEquals(0, bd("2").compareTo(items.get(1).get("weight").decimalValue()));
    }

    @Test
    void unsuccessfulProviderResponseDoesNotReturnFreeShipping() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://sandbox.melhorenvio.com.br/api/v2/me/shipment/calculate"))
                .andRespond(withServiceUnavailable());

        MelhorEnvioShippingProvider provider = new MelhorEnvioShippingProvider(
                builder.build(), objectMapper, "test-token", "01001000", "57Brasil (teste@example.com)", true);
        assertThrows(ExternalProviderException.class, () -> provider.quote("20040002", List.of(
                new ShippingProduct("A", bd("1"), bd("1"), bd("1"), bd("1"), bd("10"), 1)
        )));
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }
}
