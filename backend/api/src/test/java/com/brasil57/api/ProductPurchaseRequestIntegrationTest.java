package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brasil57.application.ShippingProvider;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Product;
import com.brasil57.domain.ProductPurchaseRequest;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.ProductPurchaseRequestRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "brasil57.environment=Testing")
class ProductPurchaseRequestIntegrationTest extends PostgresIntegrationTestBase {
    @TestConfiguration
    static class ShippingConfig {
        @Bean
        @Primary
        ShippingProvider shippingProvider() {
            return (cep, products) -> List.of(new ShippingProvider.ShippingOption("1", "Entrega", new BigDecimal("10"), 2));
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired CategoryRepository categoryRepository;
    @Autowired BrandRepository brandRepository;
    @Autowired ProductRepository productRepository;
    @Autowired ProductPurchaseRequestRepository purchaseRequestRepository;

    @Test
    void publicUnpricedItemsCanBeSavedWithoutPriceButCannotBeCheckedOut() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category c = new Category(); c.setName("Teste"); c.setSlug("cat-u-" + suffix); categoryRepository.saveAndFlush(c);
        Brand b = new Brand(); b.setName("Teste"); b.setSlug("brand-u-" + suffix); brandRepository.saveAndFlush(b);

        Product product = new Product();
        product.setName("Peça sob consulta"); product.setSlug("peca-" + suffix); product.setSku("57BR-" + suffix);
        product.setCategoryId(c.getId()); product.setBrandId(b.getId());
        product.setCatalogVisible(true); product.setInventory(new InventoryItem());

        Product hidden = new Product();
        hidden.setName("Rascunho"); hidden.setSlug("hidden-" + suffix); hidden.setSku("HIDDEN-" + suffix);
        hidden.setCategoryId(c.getId()); hidden.setBrandId(b.getId());
        hidden.setInventory(new InventoryItem());
        productRepository.saveAllAndFlush(List.of(product, hidden));

        String key = UUID.randomUUID().toString().replace("-", "");
        mockMvc.perform(post("/api/v1/cart/items").header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("productId", product.getId(), "quantity", 1))))
                .andExpect(status().isUnauthorized());

        Cookie cookie = register("cart-" + suffix + "@example.test");

        mockMvc.perform(post("/api/v1/cart/items").cookie(cookie).header("Origin", "http://localhost")
                        .header("Idempotency-Key", UUID.randomUUID().toString().replace("-", ""))
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("productId", hidden.getId(), "quantity", 1))))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/cart/items").cookie(cookie).header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("productId", product.getId(), "quantity", 1))))
                .andExpect(status().isNoContent());

        JsonNode cart = objectMapper.readTree(mockMvc.perform(get("/api/v1/cart").cookie(cookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode item = cart.get("items").get(0);
        String itemId = item.get("id").asText();
        assertTrue(item.get("price").isNull());
        assertTrue(item.get("isConsultation").asBoolean());
        assertFalse(item.get("productUnavailable").asBoolean());
        assertTrue(item.get("needsReview").asBoolean());

        mockMvc.perform(patch("/api/v1/cart/items/" + itemId).cookie(cookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("quantity", 3))))
                .andExpect(status().isNoContent());
        mockMvc.perform(patch("/api/v1/cart/items/" + itemId).cookie(cookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("quantity", 3, "reviewedUnitPrice", 0))))
                .andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/checkout/quote").cookie(cookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("cep", "01001000"))))
                .andExpect(status().isConflict());

        product.setPublished(true); product.setPrice(new BigDecimal("15")); product.setPriceSourceReference("fonte de teste");
        productRepository.saveAndFlush(product);

        mockMvc.perform(patch("/api/v1/cart/items/" + itemId).cookie(cookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("quantity", 3, "reviewedUnitPrice", 15))))
                .andExpect(status().isNoContent());
        JsonNode reviewed = objectMapper.readTree(mockMvc.perform(get("/api/v1/cart").cookie(cookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertFalse(reviewed.get("items").get(0).get("needsReview").asBoolean());
    }

    @Test
    void savesAddressAndProductForAuthenticatedCustomerWithoutStock() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category c = new Category(); c.setName("Teste"); c.setSlug("c-req-" + suffix); categoryRepository.saveAndFlush(c);
        Brand b = new Brand(); b.setName("Teste"); b.setSlug("b-req-" + suffix); brandRepository.saveAndFlush(b);
        Product product = new Product();
        product.setName("Peça"); product.setSlug("p-req-" + suffix); product.setSku("57BR-R-" + suffix);
        product.setCategoryId(c.getId()); product.setBrandId(b.getId());
        product.setCatalogVisible(true); product.setInventory(new InventoryItem());
        productRepository.saveAndFlush(product);

        Map<String, Object> address = Map.of("quantity", 2, "cep", "01001-000", "street", "Rua A", "number", "10",
                "complement", "", "neighborhood", "Centro", "city", "São Paulo", "state", "sp");

        mockMvc.perform(post("/api/v1/products/" + product.getId() + "/purchase-requests")
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON).content(json(address)))
                .andExpect(status().isUnauthorized());

        Cookie cookie = register(suffix + "@example.test");
        mockMvc.perform(post("/api/v1/products/" + product.getId() + "/purchase-requests").cookie(cookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("quantity", 2, "cep", "123", "street", "Rua A", "number", "10",
                                "neighborhood", "Centro", "city", "São Paulo", "state", "SP"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/products/" + UUID.randomUUID() + "/purchase-requests").cookie(cookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON).content(json(address)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/products/" + product.getId() + "/purchase-requests").cookie(cookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON).content(json(address)))
                .andExpect(status().isAccepted());

        ProductPurchaseRequest saved = purchaseRequestRepository.findAll().stream()
                .filter(x -> x.getProductId().equals(product.getId())).findFirst().orElseThrow();
        assertEquals("01001000", saved.getCep());
        assertEquals("SP", saved.getState());
        assertEquals(2, saved.getQuantity());
    }

    private Cookie register(String email) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/account/register").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", "Cliente Teste", "email", email, "phone", "11999999999",
                                "password", "StrongPassword1!", "confirmPassword", "StrongPassword1!"))))
                .andExpect(status().isOk()).andReturn();
        return res.getResponse().getCookie("BRASIL57_SESSION");
    }

    private String json(Object o) throws Exception {
        return objectMapper.writeValueAsString(o);
    }
}
