package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brasil57.application.ShippingProvider;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Cart;
import com.brasil57.domain.CartItem;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderStatus;
import com.brasil57.domain.Product;
import com.brasil57.domain.StoreUser;
import com.brasil57.infrastructure.providers.ExternalProviderException;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CartItemRepository;
import com.brasil57.infrastructure.repository.CartRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.OrderItemRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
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
class OrderEndpointIntegrationTest extends PostgresIntegrationTestBase {

    static class ControlledShippingProvider implements ShippingProvider {
        final AtomicBoolean fail = new AtomicBoolean(false);
        final AtomicReference<BigDecimal> price = new AtomicReference<>(new BigDecimal("6"));
        final AtomicReference<CountDownLatch> started = new AtomicReference<>();
        final AtomicReference<CountDownLatch> proceed = new AtomicReference<>();

        void reset() {
            fail.set(false);
            price.set(new BigDecimal("6"));
            started.set(null);
            proceed.set(null);
        }

        @Override
        public List<ShippingOption> quote(String destinationCep, List<ShippingProduct> products) {
            if (fail.get()) throw new ExternalProviderException("Indisponível");
            CountDownLatch s = started.get();
            if (s != null) s.countDown();
            CountDownLatch p = proceed.get();
            if (p != null) {
                try { p.await(10, TimeUnit.SECONDS); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }
            return List.of(new ShippingOption("delivery", "Entrega", price.get(), 3));
        }
    }

    @TestConfiguration
    static class ShippingConfig {
        @Bean
        @Primary
        ControlledShippingProvider controlledShippingProvider() {
            return new ControlledShippingProvider();
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ControlledShippingProvider shipping;
    @Autowired StoreUserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired BrandRepository brandRepository;
    @Autowired ProductRepository productRepository;
    @Autowired CartRepository cartRepository;
    @Autowired CartItemRepository cartItemRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired OrderItemRepository orderItemRepository;

    @BeforeEach
    void resetShipping() {
        shipping.reset();
    }

    @Test
    void multiProductQuoteIsRecalculatedAndPersistedWithServerPrices() throws Exception {
        SetupData setup = setupCustomerWithProduct(new BigDecimal("20"));
        Product second = saveProduct("Outro produto", new BigDecimal("12"));
        CartItem secondItem = new CartItem();
        secondItem.setCartId(setup.cartId());
        secondItem.setProductId(second.getId());
        secondItem.setQuantity(2);
        secondItem.setReviewedUnitPrice(new BigDecimal("12"));
        cartItemRepository.saveAndFlush(secondItem);

        // Quote returns 6
        JsonNode quoteRes = objectMapper.readTree(mockMvc.perform(post("/api/v1/checkout/quote")
                        .cookie(setup.cookie()).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("cep", "20040002", "price", 0, "shippingTotal", 0))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(0, new BigDecimal("6").compareTo(quoteRes.get(0).get("price").decimalValue()));

        // Shipping price changes to 8 -> stale review (6) returns 409 Conflict
        shipping.price.set(new BigDecimal("8"));
        Map<String, Object> address = Map.of("cep", "20040002", "street", "Rua A", "number", "10",
                "neighborhood", "Centro", "city", "Rio de Janeiro", "state", "RJ");
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost").header("Idempotency-Key", UUID.randomUUID().toString().replace("-", ""))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address", address, "shippingServiceId", "delivery", "reviewedShippingPrice", 6))))
                .andExpect(status().isConflict());

        // Updated review (8) -> 201 Created with server totals (20*1 + 12*2 = 44, shipping = 8)
        MvcResult created = mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost").header("Idempotency-Key", UUID.randomUUID().toString().replace("-", ""))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address", address, "shippingServiceId", "delivery", "reviewedShippingPrice", 8))))
                .andExpect(status().isCreated()).andReturn();
        UUID orderId = UUID.fromString(objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText());
        Order order = orderRepository.findById(orderId).orElseThrow();
        assertEquals(0, new BigDecimal("44").compareTo(order.getItemsTotal()));
        assertEquals(0, new BigDecimal("8").compareTo(order.getShippingTotal()));
        assertEquals(2, orderItemRepository.findByOrderIdOrderByProductIdAsc(orderId).size());
    }

    @Test
    void invalidRequestsAndShippingFailureDoNotCreateOrderOrEmptyCart() throws Exception {
        SetupData setup = setupCustomerWithProduct(new BigDecimal("20"));
        shipping.fail.set(true);

        String key = UUID.randomUUID().toString().replace("-", "");
        Map<String, Object> validOrder = Map.of(
                "address", Map.of("cep", "01001000", "street", "Rua A", "number", "10", "complement", "Apto 2",
                        "neighborhood", "Centro", "city", "São Paulo", "state", "SP"),
                "shippingServiceId", "delivery"
        );

        // Wrong origin -> 403
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://evil.example").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(json(validOrder)))
                .andExpect(status().isForbidden());

        // Different accountId -> 403
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("accountId", UUID.randomUUID(), "address", validOrder.get("address"), "shippingServiceId", "delivery"))))
                .andExpect(status().isForbidden());

        // Missing Idempotency-Key -> 400
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON).content(json(validOrder)))
                .andExpect(status().isBadRequest());

        // Invalid CEP -> 400
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("address", Map.of("cep", "123", "street", "Rua A", "number", "10",
                                "neighborhood", "Centro", "city", "São Paulo", "state", "SP"), "shippingServiceId", "delivery"))))
                .andExpect(status().isBadRequest());

        // Shipping failure -> 503 and cart preserved
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(json(validOrder)))
                .andExpect(status().isServiceUnavailable());
        assertEquals(1, cartItemRepository.findByCartId(setup.cartId()).size());

        // Retry after recovery -> 201 Created, replay -> 200 OK
        shipping.fail.set(false);
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(json(validOrder)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                        .header("Origin", "http://localhost").header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON).content(json(validOrder)))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentOrderCreationAndCartMutationPreserveConsistentSnapshot() throws Exception {
        SetupData setup = setupCustomerWithProduct(new BigDecimal("20"));
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch proceed = new CountDownLatch(1);
        shipping.started.set(started);
        shipping.proceed.set(proceed);

        String key = UUID.randomUUID().toString().replace("-", "");
        Map<String, Object> validOrder = Map.of(
                "address", Map.of("cep", "01001000", "street", "Rua A", "number", "10",
                        "neighborhood", "Centro", "city", "São Paulo", "state", "SP"),
                "shippingServiceId", "delivery"
        );

        CompletableFuture<Integer> creating = CompletableFuture.supplyAsync(() -> {
            try {
                return mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                                .header("Origin", "http://localhost").header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON).content(json(validOrder)))
                        .andReturn().getResponse().getStatus();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });

        try {
            started.await(10, TimeUnit.SECONDS);
            proceed.countDown();
            int firstStatus = creating.join();
            assertEquals(201, firstStatus);

            // Replay returns 200 and cart item is already gone (404)
            mockMvc.perform(post("/api/v1/orders").cookie(setup.cookie())
                            .header("Origin", "http://localhost").header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content(json(validOrder)))
                    .andExpect(status().isOk());
            mockMvc.perform(patch("/api/v1/cart/items/" + setup.itemId()).cookie(setup.cookie())
                            .header("Origin", "http://localhost")
                            .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("quantity", 2))))
                    .andExpect(status().isNotFound());
        } finally {
            proceed.countDown();
        }

        Order order = orderRepository.findByIdempotencyKey(key).orElseThrow();
        assertEquals(OrderStatus.AwaitingPayment, order.getStatus());
        assertEquals(0, new BigDecimal("20").compareTo(order.getItemsTotal()));
        assertEquals(0, new BigDecimal("6").compareTo(order.getShippingTotal()));
    }

    private record SetupData(Cookie cookie, UUID cartId, UUID itemId) {}

    private SetupData setupCustomerWithProduct(BigDecimal price) throws Exception {
        String email = "orders-" + UUID.randomUUID().toString().replace("-", "") + "@example.test";
        MvcResult reg = mockMvc.perform(post("/api/v1/account/register")
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", "Cliente", "email", email, "phone", "11999999999",
                                "password", "StrongPassword1!", "confirmPassword", "StrongPassword1!"))))
                .andExpect(status().isOk()).andReturn();
        Cookie cookie = reg.getResponse().getCookie("BRASIL57_SESSION");
        assertNotNull(cookie);

        StoreUser user = userRepository.findByNormalizedEmail(email.toUpperCase(Locale.ROOT)).orElseThrow();
        Product product = saveProduct("Produto", price);
        Cart cart = new Cart();
        cart.setUserId(user.getId());
        cartRepository.saveAndFlush(cart);
        CartItem item = new CartItem();
        item.setCartId(cart.getId());
        item.setProductId(product.getId());
        item.setQuantity(1);
        item.setReviewedUnitPrice(price);
        cartItemRepository.saveAndFlush(item);
        return new SetupData(cookie, cart.getId(), item.getId());
    }

    private Product saveProduct(String name, BigDecimal price) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category c = new Category(); c.setName("Cat"); c.setSlug("cat-" + suffix); categoryRepository.saveAndFlush(c);
        Brand b = new Brand(); b.setName("Brand"); b.setSlug("brand-" + suffix); brandRepository.saveAndFlush(b);
        Product p = new Product();
        p.setName(name); p.setSlug("prod-" + suffix); p.setSku("SKU-" + suffix);
        p.setCategoryId(c.getId()); p.setBrandId(b.getId());
        p.setPrice(price); p.setPriceSourceReference("tabela de preço"); p.setPublished(true);
        p.setWeightKg(BigDecimal.ONE); p.setWidthCm(BigDecimal.ONE);
        p.setHeightCm(BigDecimal.ONE); p.setLengthCm(BigDecimal.ONE);
        p.setInventory(new InventoryItem());
        return productRepository.saveAndFlush(p);
    }

    private String json(Object o) throws Exception {
        return objectMapper.writeValueAsString(o);
    }
}
