package com.brasil57.infrastructure.providers;

public final class StripePaymentGateway extends UnconfiguredPaymentGateway {
    @Override
    public String provider() {
        return "stripe";
    }
}
