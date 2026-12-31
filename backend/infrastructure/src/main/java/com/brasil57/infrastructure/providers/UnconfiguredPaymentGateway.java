package com.brasil57.infrastructure.providers;

import com.brasil57.application.PaymentGateway;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;

public abstract class UnconfiguredPaymentGateway implements PaymentGateway {
    @Override
    public Collection<PaymentMethod> availableMethods() {
        return Collections.emptyList();
    }

    @Override
    public ChargeResult createCharge(CreateChargeRequest request) {
        throw unavailable();
    }

    @Override
    public ChargeResult getCharge(String providerPaymentId) {
        throw unavailable();
    }

    @Override
    public void cancel(String providerPaymentId, String idempotencyKey) {
        throw unavailable();
    }

    @Override
    public void refund(String providerPaymentId, BigDecimal amount, String idempotencyKey) {
        throw unavailable();
    }

    @Override
    public boolean verifyWebhook(byte[] payload, Map<String, String> headers) {
        return false;
    }

    @Override
    public GatewayWebhookEvent parseWebhook(byte[] payload) {
        throw unavailable();
    }

    private static UnsupportedOperationException unavailable() {
        return new UnsupportedOperationException("Gateway de pagamento ainda não configurado.");
    }
}
