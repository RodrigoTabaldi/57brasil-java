package com.brasil57.infrastructure.providers;

public final class AbacatePayPaymentGateway extends UnconfiguredPaymentGateway {
    @Override
    public String provider() {
        return "abacatepay";
    }
}
