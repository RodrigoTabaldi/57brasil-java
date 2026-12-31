package com.brasil57.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.brasil57.application.PaymentProvider;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderItem;
import com.brasil57.domain.OrderStatus;
import com.brasil57.domain.PaymentNotification;
import com.brasil57.domain.Product;
import com.brasil57.infrastructure.messaging.PaymentNotificationQueue;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.InventoryRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.PaymentNotificationRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.service.OrderReservationService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest(properties = {
        "brasil57.payment.enable-webhook=false",
        "brasil57.worker.keep-alive=false"
})
class PaymentNotificationWorkerIntegrationTest {
    private static final String EXTERNAL_DB = System.getenv("BRASIL57_TEST_DATABASE");
    private static final PostgreSQLContainer<?> POSTGRES;

    static {
        if (EXTERNAL_DB == null || EXTERNAL_DB.isBlank()) {
            POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("brasil57_worker_test")
                    .withUsername("brasil57_test")
                    .withPassword("disposable-local-test-only");
            POSTGRES.start();
        } else {
            POSTGRES = null;
        }
    }

    @DynamicPropertySource
    static void registerDb(DynamicPropertyRegistry registry) {
        if (EXTERNAL_DB != null && !EXTERNAL_DB.isBlank()) {
            registry.add("brasil57.db.default", () -> EXTERNAL_DB);
        } else {
            registry.add("brasil57.db.default", () ->
                    "Host=" + POSTGRES.getHost()
                            + ";Port=" + POSTGRES.getMappedPort(5432)
                            + ";Database=" + POSTGRES.getDatabaseName()
                            + ";Username=" + POSTGRES.getUsername()
                            + ";Password=" + POSTGRES.getPassword());
        }
    }

    @Autowired @Qualifier("primaryDataSource") DataSource primaryDataSource;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired OrderReservationService orderReservationService;
    @Autowired CategoryRepository categoryRepository;
    @Autowired BrandRepository brandRepository;
    @Autowired ProductRepository productRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired InventoryRepository inventoryRepository;
    @Autowired PaymentNotificationRepository notificationRepository;

    @BeforeEach
    void migrate() {
        Flyway.configure()
                .dataSource(primaryDataSource)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("0")
                .load()
                .migrate();
    }

    @Test
    void pendingProviderStatusRemainsDueForReconciliation() {
        String paymentId = String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L));
        PaymentNotification notif = new PaymentNotification();
        notif.setRequestId(UUID.randomUUID().toString().replace("-", ""));
        notif.setPaymentId(paymentId);
        notificationRepository.saveAndFlush(notif);

        PaymentProvider fakeProvider = fakeProvider(new PaymentProvider.PaymentResult(
                paymentId, UUID.randomUUID().toString(), new BigDecimal("15"), "BRL", "pending"));
        PaymentNotificationWorker worker = new PaymentNotificationWorker(
                jdbcTemplate, fakeProvider, orderReservationService, new PaymentNotificationQueue(null, null));

        worker.processBatch(notif.getId());

        PaymentNotification updated = notificationRepository.findById(notif.getId()).orElseThrow();
        assertNull(updated.getProcessedAt());
        assertEquals("NotApproved", updated.getOutcome());
        assertTrue(updated.getAttempts() >= 1);
        assertTrue(updated.getNextAttemptAt().isAfter(updated.getReceivedAt()));
    }

    @Test
    void workerConfirmsInboxPaymentOnce() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category cat = new Category(); cat.setName("Teste"); cat.setSlug("cat-" + suffix);
        categoryRepository.saveAndFlush(cat);
        Brand brand = new Brand(); brand.setName("Teste"); brand.setSlug("brand-" + suffix);
        brandRepository.saveAndFlush(brand);

        Product product = new Product();
        product.setName("Peça de teste"); product.setSlug("teste-" + suffix); product.setSku("TEST-" + suffix);
        product.setCategoryId(cat.getId()); product.setBrandId(brand.getId());
        product.setPrice(new BigDecimal("10")); product.setPublished(true);
        InventoryItem inv = new InventoryItem(); inv.setOnHand(1); inv.setReserved(1);
        product.setInventory(inv);
        productRepository.saveAndFlush(product);

        Order order = new Order();
        order.setCartId(UUID.randomUUID());
        order.setIdempotencyKey(UUID.randomUUID().toString().replace("-", ""));
        order.setRequestHash("A".repeat(64));
        order.setBuyerEmail("buyer@example.com");
        order.setItemsTotal(new BigDecimal("10"));
        order.setShippingTotal(new BigDecimal("5"));
        OrderItem oi = new OrderItem();
        oi.setOrder(order); oi.setProductId(product.getId()); oi.setSku(product.getSku());
        oi.setName(product.getName()); oi.setQuantity(1); oi.setUnitPrice(new BigDecimal("10"));
        order.getItems().add(oi);
        orderRepository.saveAndFlush(order);

        String paymentId = String.valueOf(ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L));
        PaymentNotification notif = new PaymentNotification();
        notif.setRequestId(UUID.randomUUID().toString().replace("-", ""));
        notif.setPaymentId(paymentId);
        notificationRepository.saveAndFlush(notif);

        PaymentProvider fakeProvider = fakeProvider(new PaymentProvider.PaymentResult(
                paymentId, order.getId().toString(), new BigDecimal("15"), "BRL", "approved"));
        PaymentNotificationWorker worker = new PaymentNotificationWorker(
                jdbcTemplate, fakeProvider, orderReservationService, new PaymentNotificationQueue(null, null));

        worker.processBatch(notif.getId());

        PaymentNotification updated = notificationRepository.findById(notif.getId()).orElseThrow();
        assertNotNull(updated.getProcessedAt());
        assertEquals("Confirmed", updated.getOutcome());
        assertEquals(OrderStatus.Paid, orderRepository.findById(order.getId()).orElseThrow().getStatus());
        InventoryItem finalStock = inventoryRepository.findById(product.getId()).orElseThrow();
        assertEquals(0, finalStock.getOnHand());
        assertEquals(0, finalStock.getReserved());
    }

    private static PaymentProvider fakeProvider(PaymentProvider.PaymentResult result) {
        AtomicReference<PaymentProvider.PaymentResult> ref = new AtomicReference<>(result);
        return new PaymentProvider() {
            @Override
            public PaymentPreference createPreference(UUID orderId, String buyerEmail, List<PaymentItem> items, BigDecimal shippingPrice) {
                throw new UnsupportedOperationException();
            }

            @Override
            public PaymentResult getPayment(String paymentId) {
                return ref.get();
            }

            @Override
            public boolean verifyWebhook(String signature, String requestId, String paymentId) {
                return false;
            }
        };
    }
}
