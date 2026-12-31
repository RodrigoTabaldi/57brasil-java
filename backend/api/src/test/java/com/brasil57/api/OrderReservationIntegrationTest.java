package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.brasil57.application.PaymentProvider;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Cart;
import com.brasil57.domain.CartItem;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderStatus;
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
import com.brasil57.infrastructure.service.OrderReservationService;
import com.brasil57.infrastructure.service.OrderReservationService.ConfirmPaymentOutcome;
import com.brasil57.infrastructure.service.OrderReservationService.OrderDeliveryAddress;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderOutcome;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@TestPropertySource(properties = "brasil57.environment=Testing")
class OrderReservationIntegrationTest extends PostgresIntegrationTestBase {
    @Autowired OrderReservationService reservationService;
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
    void customerAndAddressAreSnapshottedAndReplaysCannotChangeThem() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        StoreUser user = createUser("buyer-" + suffix + "@example.test", "Nome original", "11999999999");
        StoreUser other = createUser("other-" + suffix + "@example.test", "Outra conta", "11999999998");
        Product product = createProduct(suffix, 2);
        Cart cart = createCart(user.getId(), product.getId(), 1);

        OrderDeliveryAddress address = new OrderDeliveryAddress("01001000", "Rua A", "12", "Apto 2", "Centro", "São Paulo", "sp");
        String key = UUID.randomUUID().toString().replace("-", "");

        assertEquals(ReserveOrderOutcome.Conflict, reservationService.reserveForCustomer(other.getId(), cart.getId(), address, new BigDecimal("5"), UUID.randomUUID().toString().replace("-", "")).outcome());
        ReserveOrderResult res = reservationService.reserveForCustomer(user.getId(), cart.getId(), address, new BigDecimal("5"), key);
        assertEquals(ReserveOrderOutcome.Created, res.outcome());
        assertEquals(ReserveOrderOutcome.Replayed, reservationService.reserveForCustomer(user.getId(), cart.getId(), address, new BigDecimal("5"), key).outcome());

        OrderDeliveryAddress changedAddress = new OrderDeliveryAddress("01001000", "Rua A", "13", "Apto 2", "Centro", "São Paulo", "sp");
        assertEquals(ReserveOrderOutcome.Conflict, reservationService.reserveForCustomer(user.getId(), cart.getId(), changedAddress, new BigDecimal("5"), key).outcome());

        user.setFullName("Nome alterado");
        userRepository.saveAndFlush(user);

        Order order = orderRepository.findById(res.orderId()).orElseThrow();
        assertEquals(OrderStatus.AwaitingPayment, order.getStatus());
        assertEquals("Nome original", order.getBuyerName());
        assertEquals("SP", order.getShippingState());
        assertEquals(1, orderItemRepository.findByOrderIdOrderByProductIdAsc(order.getId()).size());
    }

    @Test
    void concurrentReservationsNeverExceedStockAndReplayIsIdempotent() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Product product = createProduct(suffix, 1);
        Cart cart1 = createCart(null, product.getId(), 1);
        Cart cart2 = createCart(null, product.getId(), 1);

        String k1 = UUID.randomUUID().toString().replace("-", "");
        String k2 = UUID.randomUUID().toString().replace("-", "");

        CompletableFuture<ReserveOrderResult> f1 = CompletableFuture.supplyAsync(() ->
                reservationService.reserve(cart1.getId(), "buyer@example.com", new BigDecimal("5"), k1));
        CompletableFuture<ReserveOrderResult> f2 = CompletableFuture.supplyAsync(() ->
                reservationService.reserve(cart2.getId(), "buyer@example.com", new BigDecimal("5"), k2));
        List<ReserveOrderResult> results = List.of(f1.join(), f2.join());

        assertEquals(1, results.stream().filter(r -> r.outcome() == ReserveOrderOutcome.Created).count());
        assertEquals(1, results.stream().filter(r -> r.outcome() == ReserveOrderOutcome.OutOfStock).count());

        ReserveOrderResult winner = results.get(0).outcome() == ReserveOrderOutcome.Created ? results.get(0) : results.get(1);
        UUID winnerCart = results.get(0).outcome() == ReserveOrderOutcome.Created ? cart1.getId() : cart2.getId();
        String winnerKey = results.get(0).outcome() == ReserveOrderOutcome.Created ? k1 : k2;

        ReserveOrderResult replay = reservationService.reserve(winnerCart, "buyer@example.com", new BigDecimal("5"), winnerKey);
        assertEquals(ReserveOrderOutcome.Replayed, replay.outcome());
        assertEquals(winner.orderId(), replay.orderId());
        assertEquals(ReserveOrderOutcome.Conflict, reservationService.reserve(winnerCart, "other@example.com", new BigDecimal("5"), winnerKey).outcome());

        assertEquals(1, inventoryRepository.findById(product.getId()).orElseThrow().getReserved());
        assertTrue(reservationService.cancelUnpaid(winner.orderId()));
        assertFalse(reservationService.cancelUnpaid(winner.orderId()));
        assertEquals(0, inventoryRepository.findById(product.getId()).orElseThrow().getReserved());

        // Confirm payment commits inventory
        Cart nextCart = createCart(null, product.getId(), 1);
        String sharedKey = UUID.randomUUID().toString().replace("-", "");
        ReserveOrderResult created = reservationService.reserve(nextCart.getId(), "buyer@example.com", new BigDecimal("5"), sharedKey);
        assertEquals(ReserveOrderOutcome.Created, created.outcome());

        String payId = String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L));
        assertEquals(ConfirmPaymentOutcome.Mismatch, reservationService.confirmPayment(new PaymentProvider.PaymentResult(payId, created.orderId().toString(), new BigDecimal("14"), "BRL", "approved")));
        assertEquals(ConfirmPaymentOutcome.Mismatch, reservationService.confirmPayment(new PaymentProvider.PaymentResult(payId, created.orderId().toString(), new BigDecimal("15"), "USD", "approved")));
        assertEquals(ConfirmPaymentOutcome.Confirmed, reservationService.confirmPayment(new PaymentProvider.PaymentResult(payId, created.orderId().toString(), new BigDecimal("15"), "BRL", "approved")));
        assertEquals(ConfirmPaymentOutcome.Replayed, reservationService.confirmPayment(new PaymentProvider.PaymentResult(payId, created.orderId().toString(), new BigDecimal("15"), "BRL", "approved")));
        assertEquals(ConfirmPaymentOutcome.ConflictingPayment, reservationService.confirmPayment(new PaymentProvider.PaymentResult(payId + "9", created.orderId().toString(), new BigDecimal("15"), "BRL", "approved")));

        InventoryItem stock = inventoryRepository.findById(product.getId()).orElseThrow();
        assertEquals(0, stock.getReserved());
        assertEquals(0, stock.getOnHand());
    }

    private StoreUser createUser(String email, String fullName, String phone) {
        StoreUser u = new StoreUser();
        u.setUserName(email); u.setNormalizedUserName(email.toUpperCase(Locale.ROOT));
        u.setEmail(email); u.setNormalizedEmail(email.toUpperCase(Locale.ROOT));
        u.setFullName(fullName); u.setPhoneNumber(phone);
        return userRepository.saveAndFlush(u);
    }

    private Product createProduct(String suffix, int onHand) {
        Category c = new Category(); c.setName("Cat"); c.setSlug("cat-" + suffix);
        categoryRepository.saveAndFlush(c);
        Brand b = new Brand(); b.setName("Brand"); b.setSlug("brand-" + suffix);
        brandRepository.saveAndFlush(b);
        Product p = new Product();
        p.setName("Peça original"); p.setSlug("piece-" + suffix); p.setSku("SKU-" + suffix);
        p.setCategoryId(c.getId()); p.setBrandId(b.getId());
        p.setPrice(new BigDecimal("10")); p.setPublished(true);
        InventoryItem inv = new InventoryItem(); inv.setOnHand(onHand);
        p.setInventory(inv);
        return productRepository.saveAndFlush(p);
    }

    private Cart createCart(UUID userId, UUID productId, int qty) {
        Cart cart = new Cart();
        cart.setUserId(userId);
        cartRepository.saveAndFlush(cart);
        CartItem item = new CartItem();
        item.setCartId(cart.getId()); item.setProductId(productId); item.setQuantity(qty);
        cartItemRepository.saveAndFlush(item);
        return cart;
    }
}
