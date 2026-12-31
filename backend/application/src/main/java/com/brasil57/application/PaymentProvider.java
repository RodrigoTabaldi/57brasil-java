package com.brasil57.application;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.UUID;

public interface PaymentProvider {
    PaymentPreference createPreference(UUID orderId, String buyerEmail, List<PaymentItem> items, BigDecimal shippingPrice);

    PaymentResult getPayment(String paymentId);

    boolean verifyWebhook(String signature, String requestId, String paymentId);

    record PaymentItem(String sku, String name, int quantity, BigDecimal unitPrice) {}

    record PaymentPreference(String providerId, URI checkoutUrl) {}

    record PaymentResult(String providerPaymentId, String externalReference, BigDecimal amount, String currency, String status) {}
}
