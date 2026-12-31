package com.brasil57.application;

import java.math.BigDecimal;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

public interface PaymentGateway {
    String provider();

    Collection<PaymentMethod> availableMethods();

    ChargeResult createCharge(CreateChargeRequest request);

    ChargeResult getCharge(String providerPaymentId);

    void cancel(String providerPaymentId, String idempotencyKey);

    void refund(String providerPaymentId, BigDecimal amount, String idempotencyKey);

    boolean verifyWebhook(byte[] payload, Map<String, String> headers);

    GatewayWebhookEvent parseWebhook(byte[] payload);

    enum PaymentMethod { Pix, CreditCard, Boleto }

    enum GatewayPaymentStatus { Pending, Paid, Failed, Cancelled, Refunded }

    record CreateChargeRequest(UUID orderId, BigDecimal amount, String currency, PaymentMethod method, String idempotencyKey) {}

    record ChargeResult(String providerPaymentId, GatewayPaymentStatus status, URI paymentUrl, OffsetDateTime expiresAt) {}

    record GatewayWebhookEvent(String eventId, String providerPaymentId, GatewayPaymentStatus status) {}
}
