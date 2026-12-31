package com.brasil57.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class ProductPublicationPolicy {
    private static final BigDecimal MAX_PRICE = new BigDecimal("9999999999.99");

    private ProductPublicationPolicy() {}

    public static boolean validPrice(BigDecimal price) {
        if (price == null) {
            return false;
        }
        return price.compareTo(BigDecimal.ZERO) >= 0
                && price.compareTo(MAX_PRICE) <= 0
                && price.setScale(2, RoundingMode.HALF_UP).compareTo(price) == 0;
    }

    public static boolean canPublish(Product product, String brandSlug) {
        return canPublish(product, brandSlug, false);
    }

    public static boolean canPublish(Product product, String brandSlug, boolean hasApplications) {
        if (product == null || brandSlug == null) {
            return false;
        }
        boolean hasFamilies = product.getVehicleFamilies() != null && product.getVehicleFamilies().length > 0;
        return product.getPrice() != null
                && product.getPrice().compareTo(BigDecimal.ZERO) > 0
                && validPrice(product.getPrice())
                && !"marca-a-confirmar".equals(brandSlug)
                && validReference(product.getPriceSourceReference())
                && ((!hasFamilies && !hasApplications) || validReference(product.getCompatibilitySourceReference()))
                && isPositive(product.getWeightKg())
                && isPositive(product.getHeightCm())
                && isPositive(product.getWidthCm())
                && isPositive(product.getLengthCm());
    }

    public static boolean validReference(String reference) {
        if (reference == null || reference.isBlank()) {
            return false;
        }
        int len = reference.trim().length();
        return len >= 5 && len <= 200;
    }

    private static boolean isPositive(BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) > 0;
    }
}
