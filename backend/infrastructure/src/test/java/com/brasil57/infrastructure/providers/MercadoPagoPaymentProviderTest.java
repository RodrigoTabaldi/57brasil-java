package com.brasil57.infrastructure.providers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.brasil57.application.PaymentProvider.PaymentItem;
import com.brasil57.application.PaymentProvider.PaymentPreference;
import com.brasil57.application.PaymentProvider.PaymentResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class MercadoPagoPaymentProviderTest {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void createsHostedPreferenceWithHistoricalServerAmounts() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AtomicReference<String> payload = new AtomicReference<>();

        server.expect(requestTo("https://api.mercadopago.com/checkout/preferences"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-token"))
                .andExpect(req -> payload.set(req.getBody().toString()))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":\"pref-123\",\"init_point\":\"https://www.mercadopago.com.br/checkout/v1/redirect\"}"));

        MercadoPagoPaymentProvider provider = new MercadoPagoPaymentProvider(
                builder.build(), objectMapper, "test-token", "test-secret", URI.create("https://loja.example"));
        UUID orderId = UUID.randomUUID();
        PaymentPreference pref = provider.createPreference(orderId, "cliente@example.com",
                List.of(new PaymentItem("SKU", "Peça", 2, new BigDecimal("50"))), new BigDecimal("10"));

        assertEquals("pref-123", pref.providerId());
        assertTrue(payload.get().contains(orderId.toString()));
        assertTrue(payload.get().contains("\"unit_price\":50"));
        assertTrue(payload.get().contains("\"unit_price\":10"));
        assertTrue(payload.get().contains("https://loja.example/api/v1/payments/mercado-pago/webhooks"));
    }

    @Test
    void rejectsCheckoutUrlOutsideMercadoPagoDomain() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.mercadopago.com/checkout/preferences"))
                .andRespond(withStatus(HttpStatus.CREATED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":\"pref-123\",\"init_point\":\"https://evilmercadopago.com.br/checkout\"}"));

        MercadoPagoPaymentProvider provider = new MercadoPagoPaymentProvider(
                builder.build(), objectMapper, "test-token", "test-secret", URI.create("https://loja.example"));
        assertThrows(InvalidProviderResponseException.class, () -> provider.createPreference(
                UUID.randomUUID(), "cliente@example.com",
                List.of(new PaymentItem("SKU", "Peça", 1, new BigDecimal("10"))), BigDecimal.ZERO));
    }

    @Test
    void readsCurrencyAndAmountFromAuthenticatedPayment() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.mercadopago.com/v1/payments/123"))
                .andRespond(withSuccess(
                        "{\"external_reference\":\"order-1\",\"transaction_amount\":15.00,\"currency_id\":\"BRL\",\"status\":\"approved\"}",
                        MediaType.APPLICATION_JSON));

        MercadoPagoPaymentProvider provider = new MercadoPagoPaymentProvider(
                builder.build(), objectMapper, "test-token", "test-secret", URI.create("https://loja.example"));
        PaymentResult payment = provider.getPayment("123");
        assertEquals("BRL", payment.currency());
        assertEquals(0, new BigDecimal("15").compareTo(payment.amount()));
        assertEquals("approved", payment.status());
    }

    @Test
    void validatesWebhookSignatureAndRejectsTampering() throws Exception {
        String manifest = "id:123;request-id:req-1;ts:123456;";
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String digest = HexFormat.of().formatHex(mac.doFinal(manifest.getBytes(StandardCharsets.UTF_8)));

        MercadoPagoPaymentProvider provider = new MercadoPagoPaymentProvider(
                RestClient.builder().build(), objectMapper, "token", "secret", URI.create("https://loja.example"));
        assertTrue(provider.verifyWebhook("ts=123456,v1=" + digest, "req-1", "123"));
        assertFalse(provider.verifyWebhook("ts=123456,v1=" + digest, "req-2", "123"));
        assertFalse(provider.verifyWebhook("ts=123456,v1=" + digest + ",v1=" + digest, "req-1", "123"));
    }
}
