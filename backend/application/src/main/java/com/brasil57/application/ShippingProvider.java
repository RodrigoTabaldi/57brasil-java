package com.brasil57.application;

import java.math.BigDecimal;
import java.util.List;

public interface ShippingProvider {
    List<ShippingOption> quote(String destinationCep, List<ShippingProduct> products);

    record ShippingProduct(
            String sku,
            BigDecimal widthCm,
            BigDecimal heightCm,
            BigDecimal lengthCm,
            BigDecimal weightKg,
            BigDecimal unitPrice,
            int quantity
    ) {}

    record ShippingOption(
            String serviceId,
            String name,
            BigDecimal price,
            int deliveryDays
    ) {}
}
