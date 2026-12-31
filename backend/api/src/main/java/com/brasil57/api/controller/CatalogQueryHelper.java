package com.brasil57.api.controller;

import com.brasil57.domain.Product;
import com.brasil57.domain.ProductPublicationPolicy;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class CatalogQueryHelper {
    private CatalogQueryHelper() {}

    public static final String DISCOVERY_BASE_WHERE = " " + """
            p."CatalogVisible" = true
            AND p."Inactive" = false
            AND p."Sku" LIKE '57BR-%'
            AND (p."Published" = false OR p."Price" <= 0 OR p."PriceSourceReference" IS NULL OR length(trim(p."PriceSourceReference")) < 5)
            """;

    public static final String PURCHASABLE_BASE_WHERE = " " + """
            p."Published" = true
            AND p."Inactive" = false
            AND p."Price" > 0
            AND p."PriceSourceReference" IS NOT NULL
            AND length(trim(p."PriceSourceReference")) >= 5
            """;

    public static boolean hasVerifiedPrice(Product p) {
        return p.isPublished()
                && !p.isInactive()
                && p.getPrice() != null && p.getPrice().compareTo(BigDecimal.ZERO) > 0
                && ProductPublicationPolicy.validReference(p.getPriceSourceReference());
    }

    public static boolean isPublicConsultation(Product p) {
        return !p.isInactive()
                && p.isCatalogVisible()
                && p.getSku() != null && p.getSku().startsWith("57BR-")
                && !hasVerifiedPrice(p);
    }

    public static boolean validFilters(String q, BigDecimal minPrice, BigDecimal maxPrice) {
        if (q != null && q.length() > 120) return false;
        if (minPrice != null && minPrice.compareTo(BigDecimal.ZERO) < 0) return false;
        if (maxPrice != null && maxPrice.compareTo(BigDecimal.ZERO) < 0) return false;
        if (minPrice != null && maxPrice != null && maxPrice.compareTo(minPrice) < 0) return false;
        return true;
    }

    public static String containsPattern(String value) {
        return "%" + value.trim()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_") + "%";
    }

    public static void appendProductFilters(
            StringBuilder where,
            List<Object> params,
            String q,
            String category,
            String brand,
            String vehicleType,
            UUID vehicleVersion,
            Integer year,
            BigDecimal minPrice,
            BigDecimal maxPrice) {
        if (q != null && !q.isBlank()) {
            String pattern = containsPattern(q);
            where.append("""
                     AND (
                        p."Name" ILIKE ? ESCAPE '\\'
                        OR p."Sku" ILIKE ? ESCAPE '\\'
                        OR (p."ManufacturerCode" IS NOT NULL AND p."ManufacturerCode" ILIKE ? ESCAPE '\\')
                        OR (p."ShortDescription" IS NOT NULL AND p."ShortDescription" ILIKE ? ESCAPE '\\')
                        OR (p."Description" IS NOT NULL AND p."Description" ILIKE ? ESCAPE '\\')
                        OR b."Name" ILIKE ? ESCAPE '\\'
                        OR c."Name" ILIKE ? ESCAPE '\\'
                    )
                    """);
            for (int i = 0; i < 7; i++) params.add(pattern);
        }
        if (category != null && !category.isBlank()) {
            where.append(" AND (c.\"Slug\" = ? OR (pc.\"Slug\" IS NOT NULL AND pc.\"Slug\" = ?))");
            params.add(category);
            params.add(category);
        }
        if (vehicleType != null && !vehicleType.isBlank()) {
            where.append("""
                     AND p."CompatibilitySourceReference" IS NOT NULL
                     AND length(trim(p."CompatibilitySourceReference")) >= 5
                     AND p."VehicleFamilies" @> ARRAY[?]::text[]
                    """);
            params.add(vehicleType);
        }
        if (brand != null && !brand.isBlank()) {
            where.append(" AND b.\"Slug\" = ?");
            params.add(brand);
        }
        if (vehicleVersion != null) {
            where.append("""
                     AND p."CompatibilitySourceReference" IS NOT NULL
                     AND length(trim(p."CompatibilitySourceReference")) >= 5
                     AND EXISTS (
                        SELECT 1 FROM "ProductApplications" a
                        WHERE a."ProductId" = p."Id"
                          AND a."VehicleVersionId" = ?
                    """);
            params.add(vehicleVersion);
            if (year != null) {
                where.append(" AND a.\"StartYear\" <= ? AND a.\"EndYear\" >= ?");
                params.add(year);
                params.add(year);
            }
            where.append(")");
        }
        if (minPrice != null) {
            where.append(" AND p.\"Price\" >= ?");
            params.add(minPrice);
        }
        if (maxPrice != null) {
            where.append(" AND p.\"Price\" <= ?");
            params.add(maxPrice);
        }
    }
}
