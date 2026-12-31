package com.brasil57.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProductPublicationPolicyTest {

    @Test
    void eachProductHasItsOwnPriceIdentifierWithoutSettingAPrice() {
        Product first = new Product();
        first.setName("Primeiro"); first.setSlug("primeiro"); first.setSku("SKU-1");
        Product second = new Product();
        second.setName("Segundo"); second.setSlug("segundo"); second.setSku("SKU-2");

        assertNotNull(first.getPriceId());
        assertNotEquals(first.getPriceId(), second.getPriceId());
        assertEquals(0, BigDecimal.ZERO.compareTo(first.getPrice()));
        assertNull(first.getPriceSourceReference());
        assertFalse(ProductPublicationPolicy.canPublish(first, "marca-real"));
    }

    @ParameterizedTest
    @CsvSource({
            "0, true",
            "0.01, true",
            "9999999999.99, true",
            "-0.01, false",
            "0.001, false",
            "9999999999.999, false",
            "10000000000, false"
    })
    void pricesMustFitReaisAndCentavos(String amount, boolean valid) {
        assertEquals(valid, ProductPublicationPolicy.validPrice(new BigDecimal(amount)));
    }

    @ParameterizedTest
    @CsvSource({
            "0, marca-real, 1, 1, 1, 1",
            "10, marca-a-confirmar, 1, 1, 1, 1",
            "10, marca-real, 0, 1, 1, 1",
            "10, marca-real, 1, 0, 1, 1",
            "10, marca-real, 1, 1, 0, 1",
            "10, marca-real, 1, 1, 1, 0"
    })
    void salePublicationRequiresCompleteVerifiedFields(
            BigDecimal price, String brandSlug, BigDecimal weight, BigDecimal height, BigDecimal width, BigDecimal length) {
        Product p = product(price, weight, height, width, length);
        assertFalse(ProductPublicationPolicy.canPublish(p, brandSlug));
    }

    @Test
    void completeProductCanBePublished() {
        assertTrue(ProductPublicationPolicy.canPublish(product("10", "1", "1", "1", "1"), "marca-real"));
    }

    @Test
    void publicationRequiresDocumentReferences() {
        Product p1 = product("10", "1", "1", "1", "1");
        p1.setVehicleFamilies(new String[]{"carro"});
        p1.setPriceSourceReference(null);
        p1.setStockSourceReference("Nota fiscal 123");
        p1.setCompatibilitySourceReference("Catálogo fabricante 5");
        assertFalse(ProductPublicationPolicy.canPublish(p1, "marca-real"));

        Product p2 = product("10", "1", "1", "1", "1");
        p2.setVehicleFamilies(new String[]{"carro"});
        p2.setPriceSourceReference("Tabela preço 4");
        p2.setStockSourceReference("Nota fiscal 123");
        p2.setCompatibilitySourceReference(null);
        assertFalse(ProductPublicationPolicy.canPublish(p2, "marca-real"));
    }

    @Test
    void publicationDoesNotRequireOwnStockReference() {
        Product p = product("10", "1", "1", "1", "1");
        p.setStockSourceReference(null);
        assertTrue(ProductPublicationPolicy.canPublish(p, "marca-real"));
    }

    @Test
    void vehicleApplicationRequiresDocumentReferenceEvenWithoutVehicleFamily() {
        assertFalse(ProductPublicationPolicy.canPublish(product("10", "1", "1", "1", "1"), "marca-real", true));
    }

    private static Product product(String price, String weight, String height, String width, String length) {
        return product(new BigDecimal(price), new BigDecimal(weight), new BigDecimal(height), new BigDecimal(width), new BigDecimal(length));
    }

    private static Product product(BigDecimal price, BigDecimal weight, BigDecimal height, BigDecimal width, BigDecimal length) {
        Product p = new Product();
        p.setName("Produto");
        p.setSlug("produto");
        p.setSku("SKU");
        p.setPrice(price);
        p.setPriceSourceReference("Tabela preço 4");
        p.setStockSourceReference("Nota fiscal 123");
        p.setWeightKg(weight);
        p.setHeightCm(height);
        p.setWidthCm(width);
        p.setLengthCm(length);
        return p;
    }
}
