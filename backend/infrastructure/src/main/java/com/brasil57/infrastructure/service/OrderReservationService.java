package com.brasil57.infrastructure.service;

import com.brasil57.application.PaymentProvider;
import com.brasil57.domain.Cart;
import com.brasil57.domain.CartItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderItem;
import com.brasil57.domain.OrderStatus;
import com.brasil57.domain.Product;
import com.brasil57.domain.StoreUser;
import com.brasil57.infrastructure.repository.CartItemRepository;
import com.brasil57.infrastructure.repository.CartRepository;
import com.brasil57.infrastructure.repository.InventoryRepository;
import com.brasil57.infrastructure.repository.OrderItemRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class OrderReservationService {
    private static final BigDecimal MAX_TOTAL = new BigDecimal("9999999999.99");
    private static final Pattern SIMPLE_EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    public enum ReserveOrderOutcome { Created, Replayed, Conflict, OutOfStock, EmptyCart }
    public record ReserveOrderResult(ReserveOrderOutcome outcome, UUID orderId) {}
    public enum ConfirmPaymentOutcome { Confirmed, Replayed, NotApproved, Mismatch, ConflictingPayment }
    public record OrderCustomerSnapshot(UUID accountId, String name, String phone, String cep, String street, String number, String complement, String neighborhood, String city, String state) {}
    public record OrderDeliveryAddress(String cep, String street, String number, String complement, String neighborhood, String city, String state) {}

    private final StoreUserRepository userRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final InventoryRepository inventoryRepository;
    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;

    public OrderReservationService(
            StoreUserRepository userRepository,
            CartRepository cartRepository,
            CartItemRepository cartItemRepository,
            ProductRepository productRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            InventoryRepository inventoryRepository,
            JdbcTemplate jdbcTemplate,
            EntityManager entityManager,
            PlatformTransactionManager txManager,
            ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.inventoryRepository = inventoryRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.entityManager = entityManager;
        this.txTemplate = new TransactionTemplate(txManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.objectMapper = objectMapper;
    }

    public ReserveOrderResult reserveForCustomer(UUID accountId, UUID cartId, OrderDeliveryAddress address, BigDecimal verifiedShippingTotal, String idempotencyKey) {
        if (accountId == null || accountId.equals(new UUID(0, 0)) || address == null) {
            throw new IllegalArgumentException("Conta ou endereço inválido.");
        }
        StoreUser account = userRepository.findById(accountId).orElse(null);
        if (account == null || isBlank(account.getEmail()) || isBlank(account.getPhoneNumber())) {
            throw new IllegalArgumentException("Conta, e-mail ou telefone indisponível.");
        }
        OrderCustomerSnapshot snapshot = new OrderCustomerSnapshot(
                accountId, account.getFullName(), account.getPhoneNumber(),
                address.cep(), address.street(), address.number(), address.complement(),
                address.neighborhood(), address.city(), address.state()
        );
        return reserve(cartId, account.getEmail(), verifiedShippingTotal, idempotencyKey, snapshot);
    }

    public ConfirmPaymentOutcome confirmPayment(PaymentProvider.PaymentResult payment) {
        if (!"approved".equals(payment.status())) {
            return ConfirmPaymentOutcome.NotApproved;
        }
        if (!"BRL".equals(payment.currency())
                || isBlank(payment.providerPaymentId())
                || payment.providerPaymentId().length() > 80) {
            return ConfirmPaymentOutcome.Mismatch;
        }
        UUID orderId;
        try {
            orderId = UUID.fromString(payment.externalReference());
        } catch (Exception ex) {
            return ConfirmPaymentOutcome.Mismatch;
        }

        return txTemplate.execute(status -> {
            Order order = orderRepository.findById(orderId).orElse(null);
            if (order == null || payment.amount() == null
                    || payment.amount().compareTo(order.getItemsTotal().add(order.getShippingTotal())) != 0) {
                return ConfirmPaymentOutcome.Mismatch;
            }
            if (order.getStatus() == OrderStatus.Paid) {
                return payment.providerPaymentId().equals(order.getProviderPaymentId())
                        ? ConfirmPaymentOutcome.Replayed
                        : ConfirmPaymentOutcome.ConflictingPayment;
            }
            if (order.getStatus() != OrderStatus.AwaitingPayment) {
                return ConfirmPaymentOutcome.ConflictingPayment;
            }
            int changed = jdbcTemplate.update("""
                    UPDATE "Orders"
                    SET "Status" = ?, "ProviderPaymentId" = ?, "PaidAt" = ?
                    WHERE "Id" = ? AND "Status" = ?
                    """,
                    OrderStatus.Paid.name(),
                    payment.providerPaymentId(),
                    OffsetDateTime.now(ZoneOffset.UTC),
                    orderId,
                    OrderStatus.AwaitingPayment.name()
            );
            if (changed != 1) {
                Order current = orderRepository.findById(orderId).orElseThrow();
                return current.getStatus() == OrderStatus.Paid && payment.providerPaymentId().equals(current.getProviderPaymentId())
                        ? ConfirmPaymentOutcome.Replayed
                        : ConfirmPaymentOutcome.ConflictingPayment;
            }
            if (!order.isDropshipping()) {
                List<OrderItem> items = orderItemRepository.findByOrderIdOrderByProductIdAsc(orderId);
                for (OrderItem item : items) {
                    int committed = inventoryRepository.commitReservedStock(item.getProductId(), item.getQuantity());
                    if (committed != 1) {
                        throw new IllegalStateException("Reserva inconsistente para pagamento aprovado.");
                    }
                }
            }
            return ConfirmPaymentOutcome.Confirmed;
        });
    }

    public boolean cancelUnpaid(UUID orderId) {
        Boolean res = txTemplate.execute(status -> {
            int changed = jdbcTemplate.update("""
                    UPDATE "Orders" SET "Status" = ? WHERE "Id" = ? AND "Status" = ?
                    """, OrderStatus.Cancelled.name(), orderId, OrderStatus.AwaitingPayment.name());
            if (changed == 0) {
                return false;
            }
            Boolean dropshipping = jdbcTemplate.queryForObject(
                    "SELECT \"Dropshipping\" FROM \"Orders\" WHERE \"Id\" = ?",
                    Boolean.class,
                    orderId
            );
            if (!Boolean.TRUE.equals(dropshipping)) {
                List<OrderItem> items = orderItemRepository.findByOrderIdOrderByProductIdAsc(orderId);
                for (OrderItem item : items) {
                    int released = inventoryRepository.releaseReservedStock(item.getProductId(), item.getQuantity());
                    if (released != 1) {
                        throw new IllegalStateException("Reserva inconsistente.");
                    }
                }
            }
            return true;
        });
        return Boolean.TRUE.equals(res);
    }

    public ReserveOrderResult reserve(UUID cartId, String buyerEmail, BigDecimal shippingTotal, String idempotencyKey) {
        return reserve(cartId, buyerEmail, shippingTotal, idempotencyKey, null);
    }

    public ReserveOrderResult reserve(UUID cartId, String buyerEmail, BigDecimal shippingTotal, String idempotencyKey, OrderCustomerSnapshot customer) {
        if (cartId == null || cartId.equals(new UUID(0, 0))
                || isBlank(buyerEmail) || !SIMPLE_EMAIL.matcher(buyerEmail).matches() || buyerEmail.length() > 254
                || shippingTotal == null || shippingTotal.compareTo(BigDecimal.ZERO) < 0 || shippingTotal.compareTo(MAX_TOTAL) > 0
                || isBlank(idempotencyKey) || idempotencyKey.length() > 100) {
            throw new IllegalArgumentException("Dados de reserva inválidos.");
        }

        OrderCustomerSnapshot normalizedCustomer = null;
        if (customer != null) {
            if (customer.accountId() == null || customer.accountId().equals(new UUID(0, 0))
                    || !validText(customer.name(), 160) || !validText(customer.phone(), 30)
                    || customer.cep() == null || customer.cep().length() != 8 || !allAsciiDigits(customer.cep())
                    || !validText(customer.street(), 200) || !validText(customer.number(), 30)
                    || (customer.complement() != null && customer.complement().trim().length() > 100)
                    || !validText(customer.neighborhood(), 100) || !validText(customer.city(), 100)
                    || customer.state() == null || customer.state().length() != 2 || !allAsciiLetters(customer.state())) {
                throw new IllegalArgumentException("Dados do comprador ou endereço inválidos.");
            }
            normalizedCustomer = new OrderCustomerSnapshot(
                    customer.accountId(),
                    customer.name().trim(),
                    customer.phone().trim(),
                    customer.cep(),
                    customer.street().trim(),
                    customer.number().trim(),
                    customer.complement() == null ? null : customer.complement().trim(),
                    customer.neighborhood().trim(),
                    customer.city().trim(),
                    customer.state().toUpperCase(Locale.ROOT)
            );
        }

        String requestData = cartId.toString().replace("-", "") + "|"
                + buyerEmail.toLowerCase(Locale.ROOT) + "|"
                + shippingTotal.setScale(2, RoundingMode.HALF_UP).toPlainString();
        if (normalizedCustomer != null) {
            try {
                requestData += "|" + objectMapper.writeValueAsString(normalizedCustomer);
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        }
        String requestHash = sha256Hex(requestData);

        Order prior = orderRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (prior != null) {
            return prior.getRequestHash().equals(requestHash)
                    ? new ReserveOrderResult(ReserveOrderOutcome.Replayed, prior.getId())
                    : new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
        }

        final OrderCustomerSnapshot finalCustomer = normalizedCustomer;
        try {
            return txTemplate.execute(status -> {
                Cart cart = cartRepository.findById(cartId).orElse(null);
                if (cart == null || !cart.getExpiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
                    return new ReserveOrderResult(ReserveOrderOutcome.EmptyCart, null);
                }
                List<CartItem> cartItems = cartItemRepository.findByCartId(cartId);
                if (cartItems.isEmpty()) {
                    return new ReserveOrderResult(ReserveOrderOutcome.EmptyCart, null);
                }
                if (finalCustomer != null && !finalCustomer.accountId().equals(cart.getUserId())) {
                    return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                }
                List<UUID> productIds = cartItems.stream().map(CartItem::getProductId).distinct().toList();
                Map<UUID, Product> products = productRepository.findAllById(productIds).stream()
                        .collect(Collectors.toMap(Product::getId, Function.identity()));
                for (CartItem ci : cartItems) {
                    Product p = products.get(ci.getProductId());
                    if (p == null || !p.isPublished() || ci.getQuantity() < 1 || ci.getQuantity() > 99) {
                        return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                    }
                }

                Order order = new Order();
                order.setCartId(cartId);
                order.setBuyerEmail(buyerEmail);
                order.setShippingTotal(shippingTotal);
                if (finalCustomer != null) {
                    order.setBuyerAccountId(finalCustomer.accountId());
                    order.setBuyerName(finalCustomer.name());
                    order.setBuyerPhone(finalCustomer.phone());
                    order.setShippingCep(finalCustomer.cep());
                    order.setShippingStreet(finalCustomer.street());
                    order.setShippingNumber(finalCustomer.number());
                    order.setShippingComplement(finalCustomer.complement());
                    order.setShippingNeighborhood(finalCustomer.neighborhood());
                    order.setShippingCity(finalCustomer.city());
                    order.setShippingState(finalCustomer.state());
                }
                order.setIdempotencyKey(idempotencyKey);
                order.setRequestHash(requestHash);

                BigDecimal itemsTotal = BigDecimal.ZERO;
                for (CartItem ci : cartItems) {
                    Product p = products.get(ci.getProductId());
                    itemsTotal = itemsTotal.add(p.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity())));
                    OrderItem oi = new OrderItem();
                    oi.setOrder(order);
                    oi.setProductId(p.getId());
                    oi.setSku(p.getSku());
                    oi.setName(p.getName());
                    oi.setQuantity(ci.getQuantity());
                    oi.setUnitPrice(p.getPrice());
                    order.getItems().add(oi);
                }
                order.setItemsTotal(itemsTotal);
                orderRepository.saveAndFlush(order);

                List<CartItem> sortedItems = cartItems.stream()
                        .sorted(Comparator.comparing(CartItem::getProductId))
                        .toList();
                for (CartItem ci : sortedItems) {
                    int changed = inventoryRepository.reserveStock(ci.getProductId(), ci.getQuantity());
                    if (changed != 1) {
                        status.setRollbackOnly();
                        return new ReserveOrderResult(ReserveOrderOutcome.OutOfStock, null);
                    }
                }
                return new ReserveOrderResult(ReserveOrderOutcome.Created, order.getId());
            });
        } catch (DataIntegrityViolationException ex) {
            if (isUniqueViolation(ex)) {
                Order existing = orderRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
                return existing != null && existing.getRequestHash().equals(requestHash)
                        ? new ReserveOrderResult(ReserveOrderOutcome.Replayed, existing.getId())
                        : new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
            }
            throw ex;
        }
    }

    public static boolean isUniqueViolation(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof PSQLException psql && "23505".equals(psql.getSQLState())) {
                return true;
            }
            if (cur instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(hash);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static boolean validText(String value, int max) {
        return value != null && !value.isBlank() && value.trim().length() <= max;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean allAsciiDigits(String value) {
        return value.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    private static boolean allAsciiLetters(String value) {
        return value.chars().allMatch(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'));
    }
}
