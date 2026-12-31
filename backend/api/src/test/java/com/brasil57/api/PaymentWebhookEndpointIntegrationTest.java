package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brasil57.application.PaymentProvider;
import com.brasil57.infrastructure.repository.PaymentNotificationRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "brasil57.environment=Development",
        "brasil57.payment.enable-webhook=true",
        "brasil57.payment.access-token=test-only",
        "brasil57.payment.webhook-secret=test-only",
        "brasil57.payment.site-url=https://shop.example"
})
class PaymentWebhookEndpointIntegrationTest extends PostgresIntegrationTestBase {
    @TestConfiguration
    static class FakeProviderConfig {
        @Bean
        @Primary
        PaymentProvider fakePaymentProvider() {
            return new PaymentProvider() {
                @Override
                public PaymentPreference createPreference(UUID orderId, String buyerEmail, List<PaymentItem> items, BigDecimal shippingPrice) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public PaymentResult getPayment(String paymentId) {
                    throw new UnsupportedOperationException();
                }

                @Override
                public boolean verifyWebhook(String signature, String requestId, String paymentId) {
                    return "valid".equals(signature);
                }
            };
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired PaymentNotificationRepository notificationRepository;

    @Test
    void validSignatureIsPersistedOnceAndInvalidSignatureIsRejected() throws Exception {
        String paymentId = String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L));
        String requestId = UUID.randomUUID().toString().replace("-", "");

        mockMvc.perform(post("/api/v1/payments/mercado-pago/webhooks")
                        .param("type", "payment")
                        .param("data.id", paymentId)
                        .header("x-request-id", requestId)
                        .header("x-signature", "bad"))
                .andExpect(status().isUnauthorized());

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/payments/mercado-pago/webhooks")
                            .param("type", "payment")
                            .param("data.id", paymentId)
                            .header("x-request-id", requestId)
                            .header("x-signature", "valid"))
                    .andExpect(status().isAccepted());
        }

        assertEquals(1L, notificationRepository.countByRequestIdAndPaymentId(requestId, paymentId));
    }
}
