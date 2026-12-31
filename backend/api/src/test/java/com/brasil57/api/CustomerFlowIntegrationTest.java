package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brasil57.api.security.UserSessionService;
import com.brasil57.application.ShippingProvider;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Cart;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Product;
import com.brasil57.domain.StoreUser;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CartRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
@TestPropertySource(properties = {
        "brasil57.environment=Testing",
        "brasil57.smtp.host=127.0.0.1",
        "brasil57.smtp.port=1",
        "brasil57.smtp.from=noreply@example.test",
        "brasil57.storefront.url=https://localhost"
})
class CustomerFlowIntegrationTest extends PostgresIntegrationTestBase {
    @TestConfiguration
    static class FakeShippingConfig {
        @Bean
        @Primary
        ShippingProvider testShipping() {
            return (cep, products) -> List.of(new ShippingProvider.ShippingOption("delivery", "Entrega", new BigDecimal("5"), 4));
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired CategoryRepository categoryRepository;
    @Autowired BrandRepository brandRepository;
    @Autowired ProductRepository productRepository;
    @Autowired StoreUserRepository userRepository;
    @Autowired CartRepository cartRepository;
    @Autowired UserSessionService userSessionService;

    @Test
    void addressesAreIsolatedValidatedAndConsistentWhenDefaultIsChangedConcurrently() throws Exception {
        String email = "address-" + UUID.randomUUID().toString().replace("-", "") + "@example.test";
        String otherEmail = "other-" + UUID.randomUUID().toString().replace("-", "") + "@example.test";

        Cookie ownerCookie = registerAndGetCookie("Cliente Teste", email, "11999999999");
        Cookie strangerCookie = registerAndGetCookie("Outro Cliente", otherEmail, "11999999998");

        mockMvc.perform(get("/api/v1/account/addresses")).andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/account/addresses")
                        .cookie(ownerCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(addressPayload("Rua A", false, "123"))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/account/addresses")
                        .cookie(ownerCookie)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(addressPayload("Rua A", false, "01001000"))))
                .andExpect(status().isForbidden());

        CompletableFuture<MvcResult> f1 = CompletableFuture.supplyAsync(() -> unchecked(() ->
                mockMvc.perform(post("/api/v1/account/addresses")
                                .cookie(ownerCookie).header("Origin", "http://localhost")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(addressPayload("Rua A", true, "01001000"))))
                        .andExpect(status().isCreated()).andReturn()));
        CompletableFuture<MvcResult> f2 = CompletableFuture.supplyAsync(() -> unchecked(() ->
                mockMvc.perform(post("/api/v1/account/addresses")
                                .cookie(ownerCookie).header("Origin", "http://localhost")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(addressPayload("Rua B", true, "01001000"))))
                        .andExpect(status().isCreated()).andReturn()));
        MvcResult r1 = f1.join();
        f2.join();

        String firstId = objectMapper.readTree(r1.getResponse().getContentAsString()).get("id").asText();
        JsonNode list = objectMapper.readTree(mockMvc.perform(get("/api/v1/account/addresses").cookie(ownerCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(2, list.size());
        long defaultCount = 0;
        for (JsonNode n : list) if (n.get("isDefault").asBoolean()) defaultCount++;
        assertEquals(1, defaultCount);

        mockMvc.perform(put("/api/v1/account/addresses/" + firstId)
                        .cookie(strangerCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(addressPayload("Invadida", true, "01001000"))))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/v1/account/addresses/" + firstId)
                        .cookie(strangerCookie).header("Origin", "http://localhost"))
                .andExpect(status().isNotFound());

        mockMvc.perform(put("/api/v1/account/addresses/" + firstId)
                        .cookie(ownerCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(addressPayload("Rua atualizada", true, "01001000"))))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/account/addresses/" + firstId)
                        .cookie(ownerCookie).header("Origin", "http://localhost"))
                .andExpect(status().isNoContent());
    }

    @Test
    void passwordRecoveryDoesNotDiscloseAccountWhenSmtpFails() throws Exception {
        String email = "reset-" + UUID.randomUUID().toString().replace("-", "") + "@example.test";
        registerAndGetCookie("Teste", email, "11999999999");

        MvcResult existing = mockMvc.perform(post("/api/v1/account/forgot-password")
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email))))
                .andExpect(status().isAccepted()).andReturn();
        MvcResult missing = mockMvc.perform(post("/api/v1/account/forgot-password")
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "missing-" + UUID.randomUUID() + "@example.test"))))
                .andExpect(status().isAccepted()).andReturn();

        assertEquals(existing.getResponse().getContentAsString(), missing.getResponse().getContentAsString());
    }

    @Test
    void visitorRegistersReplaysCartActionAndRecoversAccountWithoutCrossUserAccess() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category cat = new Category(); cat.setName("Teste"); cat.setSlug("cat-" + suffix);
        categoryRepository.saveAndFlush(cat);
        Brand brand = new Brand(); brand.setName("Teste"); brand.setSlug("brand-" + suffix);
        brandRepository.saveAndFlush(brand);
        Product product = new Product();
        product.setName("Peça de teste"); product.setSlug("customer-" + suffix); product.setSku("CUSTOMER-" + suffix);
        product.setCategoryId(cat.getId()); product.setBrandId(brand.getId());
        product.setPrice(new BigDecimal("25")); product.setPriceSourceReference("fonte");
        product.setWeightKg(BigDecimal.ONE); product.setWidthCm(BigDecimal.ONE);
        product.setHeightCm(BigDecimal.ONE); product.setLengthCm(BigDecimal.ONE);
        product.setPublished(true); product.setInventory(new InventoryItem());
        productRepository.saveAndFlush(product);

        mockMvc.perform(get("/api/v1/products")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/cart")).andExpect(status().isUnauthorized());

        String email = "customer-" + suffix + "@example.test";
        Cookie customerCookie = registerAndGetCookie("Cliente Teste", email, "+5566996308666");

        JsonNode me = objectMapper.readTree(mockMvc.perform(get("/api/v1/account/me").cookie(customerCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals("66996308666", me.get("phoneNumber").asText());

        String key = UUID.randomUUID().toString();
        CompletableFuture<Integer> add1 = CompletableFuture.supplyAsync(() -> unchecked(() ->
                mockMvc.perform(post("/api/v1/cart/items").cookie(customerCookie)
                                .header("Origin", "http://localhost").header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of("productId", product.getId(), "quantity", 1))))
                        .andReturn().getResponse().getStatus()));
        CompletableFuture<Integer> add2 = CompletableFuture.supplyAsync(() -> unchecked(() ->
                mockMvc.perform(post("/api/v1/cart/items").cookie(customerCookie)
                                .header("Origin", "http://localhost").header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of("productId", product.getId(), "quantity", 1))))
                        .andReturn().getResponse().getStatus()));
        assertEquals(204, add1.join());
        assertEquals(204, add2.join());

        JsonNode cart = objectMapper.readTree(mockMvc.perform(get("/api/v1/cart").cookie(customerCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(1, cart.get("items").size());
        assertEquals(0, new BigDecimal("25").compareTo(cart.get("subtotal").decimalValue()));
        String itemId = cart.get("items").get(0).get("id").asText();

        // Conflict with same idempotency key and different qty
        mockMvc.perform(post("/api/v1/cart/items").cookie(customerCookie)
                        .header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("productId", product.getId(), "quantity", 2))))
                .andExpect(status().isConflict());

        // Price changes -> needsReview=true
        product.setPrice(new BigDecimal("30"));
        productRepository.saveAndFlush(product);

        JsonNode changedCart = objectMapper.readTree(mockMvc.perform(get("/api/v1/cart").cookie(customerCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(changedCart.get("items").get(0).get("needsReview").asBoolean());

        // Stale price review -> 409, current price -> 204
        mockMvc.perform(patch("/api/v1/cart/items/" + itemId).cookie(customerCookie)
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("quantity", 1, "reviewedUnitPrice", 25))))
                .andExpect(status().isConflict());
        mockMvc.perform(patch("/api/v1/cart/items/" + itemId).cookie(customerCookie)
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("quantity", 1, "reviewedUnitPrice", 30))))
                .andExpect(status().isNoContent());

        JsonNode reviewedCart = objectMapper.readTree(mockMvc.perform(get("/api/v1/cart").cookie(customerCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertFalse(reviewedCart.get("items").get(0).get("needsReview").asBoolean());

        // Logout invalidates cookie
        mockMvc.perform(post("/api/v1/account/logout").cookie(customerCookie).header("Origin", "http://localhost"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/cart").cookie(customerCookie)).andExpect(status().isUnauthorized());

        // Relogin & create order
        Cookie reloginCookie = loginAndGetCookie(email, "StrongPassword1!");
        String orderKey = UUID.randomUUID().toString().replace("-", "");
        Map<String, Object> orderPayload = Map.of(
                "address", Map.of("cep", "01001000", "street", "Rua histórica", "number", "1", "neighborhood", "Centro", "city", "São Paulo", "state", "SP"),
                "shippingServiceId", "delivery",
                "reviewedShippingPrice", 5,
                "reviewedItems", List.of(Map.of("productId", product.getId(), "quantity", 1, "unitPrice", 30)),
                "shippingTotal", 0, "itemsTotal", 0
        );
        MvcResult createdOrder = mockMvc.perform(post("/api/v1/orders").cookie(reloginCookie)
                        .header("Origin", "http://localhost").header("Idempotency-Key", orderKey)
                        .contentType(MediaType.APPLICATION_JSON).content(json(orderPayload)))
                .andExpect(status().isCreated()).andReturn();
        String orderId = objectMapper.readTree(createdOrder.getResponse().getContentAsString()).get("id").asText();

        // Replay returns 200
        mockMvc.perform(post("/api/v1/orders").cookie(reloginCookie)
                        .header("Origin", "http://localhost").header("Idempotency-Key", orderKey)
                        .contentType(MediaType.APPLICATION_JSON).content(json(orderPayload)))
                .andExpect(status().isOk());

        // Order detail returns no-store & total=35
        MvcResult detailRes = mockMvc.perform(get("/api/v1/orders/" + orderId).cookie(reloginCookie))
                .andExpect(status().isOk()).andReturn();
        assertTrue(detailRes.getResponse().getHeader("Cache-Control").contains("no-store"));
        JsonNode orderJson = objectMapper.readTree(detailRes.getResponse().getContentAsString());
        assertEquals(0, new BigDecimal("35").compareTo(orderJson.get("total").decimalValue()));

        // Cross-user isolation
        Cookie otherCookie = registerAndGetCookie("Outro", "other-" + suffix + "@example.test", "11999999998");
        mockMvc.perform(get("/api/v1/orders/" + orderId).cookie(otherCookie)).andExpect(status().isNotFound());

        // Expired cart resets on next add
        StoreUser user = userRepository.findByNormalizedEmail(email.toUpperCase(Locale.ROOT)).orElseThrow();
        Cart userCart = cartRepository.findByUserId(user.getId()).orElseThrow();
        userCart.setExpiresAt(OffsetDateTime.now(ZoneOffset.UTC).minusDays(1));
        cartRepository.saveAndFlush(userCart);
        JsonNode emptyCart = objectMapper.readTree(mockMvc.perform(get("/api/v1/cart").cookie(reloginCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(0, emptyCart.get("items").size());

        // Reset password invalidates active session & is single-use
        String resetToken = userSessionService.generatePasswordResetToken(user);
        mockMvc.perform(post("/api/v1/account/reset-password").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "token", resetToken, "password", "NewStrongPassword1!"))))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/account/reset-password").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "token", resetToken, "password", "AnotherPassword1!"))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/account/me").cookie(reloginCookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void registrationRejectsMissingNameAndDuplicateEmail() throws Exception {
        String email = "dup-" + UUID.randomUUID().toString().replace("-", "") + "@example.test";
        mockMvc.perform(post("/api/v1/account/register").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "phone", "11999999999", "password", "StrongPassword1!", "confirmPassword", "StrongPassword1!"))))
                .andExpect(status().isBadRequest());

        Map<String, Object> valid = Map.of("fullName", "Cliente Teste", "email", email, "phone", "11999999999", "password", "StrongPassword1!", "confirmPassword", "StrongPassword1!");
        mockMvc.perform(post("/api/v1/account/register").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON).content(json(valid)))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/account/register").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON).content(json(valid)))
                .andExpect(status().isBadRequest());
    }

    private Cookie registerAndGetCookie(String fullName, String email, String phone) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/account/register")
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", fullName, "email", email, "phone", phone,
                                "password", "StrongPassword1!", "confirmPassword", "StrongPassword1!"))))
                .andExpect(status().isOk()).andReturn();
        Cookie cookie = res.getResponse().getCookie("BRASIL57_SESSION");
        assertNotNull(cookie);
        return cookie;
    }

    private Cookie loginAndGetCookie(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/account/login")
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isOk()).andReturn();
        Cookie cookie = res.getResponse().getCookie("BRASIL57_SESSION");
        assertNotNull(cookie);
        return cookie;
    }

    private static Map<String, Object> addressPayload(String street, boolean isDefault, String cep) {
        return Map.of("recipient", "Destinatário", "phone", "11999999999", "cep", cep, "street", street,
                "number", "10", "neighborhood", "Sé", "city", "São Paulo", "state", "SP", "isDefault", isDefault);
    }

    private String json(Object obj) throws Exception {
        return objectMapper.writeValueAsString(obj);
    }

    @FunctionalInterface interface ThrowingSupplier<T> { T get() throws Exception; }
    private static <T> T unchecked(ThrowingSupplier<T> s) {
        try { return s.get(); } catch (Exception e) { throw new RuntimeException(e); }
    }
}
