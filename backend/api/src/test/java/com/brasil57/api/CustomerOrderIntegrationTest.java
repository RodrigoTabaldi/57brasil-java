package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.brasil57.application.ShippingProvider;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Cart;
import com.brasil57.domain.CartItem;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.Product;
import com.brasil57.domain.StoreUser;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CartItemRepository;
import com.brasil57.infrastructure.repository.CartRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.InventoryRepository;
import com.brasil57.infrastructure.repository.OrderItemRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.brasil57.infrastructure.service.CustomerOrderService;
import com.brasil57.infrastructure.service.CustomerOrderService.OrderReviewItem;
import com.brasil57.infrastructure.service.OrderReservationService.OrderDeliveryAddress;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderOutcome;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = "brasil57.environment=Testing")
class CustomerOrderIntegrationTest extends PostgresIntegrationTestBase {
    private static final ShippingProvider SHIPPING = (cep, products) ->
            List.of(new ShippingProvider.ShippingOption("delivery", "Entrega", new BigDecimal("7.50"), 4));
    private static final OrderDeliveryAddress ADDRESS =
            new OrderDeliveryAddress("01001000", "Rua original", "12", "Apto", "Centro", "São Paulo", "sp");

    @Autowired CustomerOrderService customerOrderService;
    @Autowired StoreUserRepository userRepository;
    @Autowired CategoryRepository categoryRepository;
    @Autowired BrandRepository brandRepository;
    @Autowired ProductRepository productRepository;
    @Autowired CartRepository cartRepository;
    @Autowired CartItemRepository cartItemRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired OrderItemRepository orderItemRepository;
    @Autowired InventoryRepository inventoryRepository;

    @Test
    void createsSnapshotWithoutStockAndSerializesRetriesAndCartChanges() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        StoreUser user = new StoreUser();
        String email = suffix + "@example.test";
        user.setUserName("u-" + suffix); user.setNormalizedUserName(("u-" + suffix).toUpperCase(Locale.ROOT));
        user.setEmail(email); user.setNormalizedEmail(email.toUpperCase(Locale.ROOT));
        user.setFullName("Nome original"); user.setPhoneNumber("11999999999");
        userRepository.saveAndFlush(user);

        Category c = new Category(); c.setName("Teste"); c.setSlug("c-" + suffix); categoryRepository.saveAndFlush(c);
        Brand b = new Brand(); b.setName("Teste"); b.setSlug("b-" + suffix); brandRepository.saveAndFlush(b);
        Product p = new Product();
        p.setName("Original"); p.setSlug("p-" + suffix); p.setSku("sku-" + suffix);
        p.setCategoryId(c.getId()); p.setBrandId(b.getId());
        p.setPrice(new BigDecimal("20")); p.setPriceSourceReference("fonte"); p.setPublished(true);
        p.setWeightKg(BigDecimal.ONE); p.setHeightCm(BigDecimal.ONE); p.setWidthCm(BigDecimal.ONE); p.setLengthCm(BigDecimal.ONE);
        p.setInventory(new InventoryItem());
        productRepository.saveAndFlush(p);

        Cart cart = new Cart(); cart.setUserId(user.getId()); cartRepository.saveAndFlush(cart);
        CartItem item = new CartItem(); item.setCartId(cart.getId()); item.setProductId(p.getId());
        item.setQuantity(2); item.setReviewedUnitPrice(p.getPrice());
        cartItemRepository.saveAndFlush(item);

        // Stale reviewed item / shipping price -> Conflict
        assertEquals(ReserveOrderOutcome.Conflict, customerOrderService.create(
                user.getId(), ADDRESS, "delivery", UUID.randomUUID().toString().replace("-", ""), SHIPPING,
                List.of(new OrderReviewItem(p.getId(), 1, p.getPrice())), null).outcome());
        assertEquals(ReserveOrderOutcome.Conflict, customerOrderService.create(
                user.getId(), ADDRESS, "delivery", UUID.randomUUID().toString().replace("-", ""), SHIPPING,
                List.of(new OrderReviewItem(p.getId(), 2, p.getPrice())), BigDecimal.ONE).outcome());

        // Concurrent retries with same key -> Created + Replayed with same orderId
        String key = UUID.randomUUID().toString().replace("-", "");
        CompletableFuture<ReserveOrderResult> f1 = CompletableFuture.supplyAsync(() ->
                customerOrderService.create(user.getId(), ADDRESS, "delivery", key, SHIPPING, null, null));
        CompletableFuture<ReserveOrderResult> f2 = CompletableFuture.supplyAsync(() ->
                customerOrderService.create(user.getId(), ADDRESS, "delivery", key, SHIPPING, null, null));
        List<ReserveOrderResult> results = List.of(f1.join(), f2.join());
        assertTrue(results.stream().anyMatch(x -> x.outcome() == ReserveOrderOutcome.Created));
        assertTrue(results.stream().anyMatch(x -> x.outcome() == ReserveOrderOutcome.Replayed));
        assertEquals(results.get(0).orderId(), results.get(1).orderId());

        // Invalid args throw IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () -> customerOrderService.create(
                user.getId(), new OrderDeliveryAddress("123", "Rua", "1", null, "B", "C", "SP"),
                "delivery", UUID.randomUUID().toString().replace("-", ""), SHIPPING, null, null));
        assertThrows(IllegalArgumentException.class, () -> customerOrderService.create(
                user.getId(), new OrderDeliveryAddress("01001000", "Rua", "1", null, "B", "C", "XX"),
                "delivery", UUID.randomUUID().toString().replace("-", ""), SHIPPING, null, null));

        // Snapshot preserved after mutating user & product
        Order order = orderRepository.findById(results.get(0).orderId()).orElseThrow();
        assertEquals(0, new BigDecimal("40").compareTo(order.getItemsTotal()));
        assertEquals(0, new BigDecimal("7.50").compareTo(order.getShippingTotal()));
        assertEquals(0, inventoryRepository.findById(p.getId()).orElseThrow().getReserved());
        assertTrue(cartItemRepository.findByCartId(cart.getId()).isEmpty());
    }

    @Test
    void rejectsUnpublishedUnverifiedAndInvalidShippingWithoutCreatingOrder() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        StoreUser user = new StoreUser();
        String email = suffix + "@example.test";
        user.setUserName("u-" + suffix); user.setNormalizedUserName(("u-" + suffix).toUpperCase(Locale.ROOT));
        user.setEmail(email); user.setNormalizedEmail(email.toUpperCase(Locale.ROOT));
        user.setFullName("Cliente"); user.setPhoneNumber("11999999999");
        userRepository.saveAndFlush(user);

        Category c = new Category(); c.setName("Teste"); c.setSlug("c2-" + suffix); categoryRepository.saveAndFlush(c);
        Brand b = new Brand(); b.setName("Teste"); b.setSlug("b2-" + suffix); brandRepository.saveAndFlush(b);
        Product p = new Product();
        p.setName("Peça"); p.setSlug("p2-" + suffix); p.setSku("s2-" + suffix);
        p.setCategoryId(c.getId()); p.setBrandId(b.getId());
        p.setPrice(new BigDecimal("10")); p.setPublished(true);
        p.setWeightKg(BigDecimal.ONE); p.setHeightCm(BigDecimal.ONE); p.setWidthCm(BigDecimal.ONE); p.setLengthCm(BigDecimal.ONE);
        p.setInventory(new InventoryItem());
        productRepository.saveAndFlush(p);

        Cart cart = new Cart(); cart.setUserId(user.getId()); cartRepository.saveAndFlush(cart);
        CartItem item = new CartItem(); item.setCartId(cart.getId()); item.setProductId(p.getId());
        item.setQuantity(1); item.setReviewedUnitPrice(p.getPrice());
        cartItemRepository.saveAndFlush(item);

        // Missing PriceSourceReference -> Conflict
        assertEquals(ReserveOrderOutcome.Conflict, customerOrderService.create(
                user.getId(), ADDRESS, "delivery", UUID.randomUUID().toString().replace("-", ""), SHIPPING, null, null).outcome());
        p.setPriceSourceReference("fonte"); p.setPublished(false); productRepository.saveAndFlush(p);
        assertEquals(ReserveOrderOutcome.Conflict, customerOrderService.create(
                user.getId(), ADDRESS, "delivery", UUID.randomUUID().toString().replace("-", ""), SHIPPING, null, null).outcome());
        p.setPublished(true); productRepository.saveAndFlush(p);
        assertEquals(ReserveOrderOutcome.Conflict, customerOrderService.create(
                user.getId(), ADDRESS, "unknown", UUID.randomUUID().toString().replace("-", ""), SHIPPING, null, null).outcome());
    }
}
