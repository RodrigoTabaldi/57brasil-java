package com.brasil57.infrastructure.service;

import com.brasil57.application.ShippingProvider;
import com.brasil57.domain.Cart;
import com.brasil57.domain.CartItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderItem;
import com.brasil57.domain.Product;
import com.brasil57.domain.ProductPublicationPolicy;
import com.brasil57.domain.StoreUser;
import com.brasil57.infrastructure.repository.CartItemRepository;
import com.brasil57.infrastructure.repository.CartRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.brasil57.infrastructure.service.OrderReservationService.OrderDeliveryAddress;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderOutcome;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Array;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CustomerOrderService {
    private static final BigDecimal MAX_TOTAL = new BigDecimal("9999999999.99");
    private static final Pattern SIMPLE_EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Set<String> STATES = Set.of(
            "AC", "AL", "AP", "AM", "BA", "CE", "DF", "ES", "GO", "MA", "MT", "MS", "MG",
            "PA", "PB", "PR", "PE", "PI", "RJ", "RN", "RS", "RO", "RR", "SC", "SP", "SE", "TO"
    );

    public record OrderReviewItem(UUID productId, int quantity, BigDecimal unitPrice) {}

    private final StoreUserRepository userRepository;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;

    public CustomerOrderService(
            StoreUserRepository userRepository,
            CartRepository cartRepository,
            CartItemRepository cartItemRepository,
            ProductRepository productRepository,
            OrderRepository orderRepository,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager txManager,
            ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.txTemplate = new TransactionTemplate(txManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.objectMapper = objectMapper;
    }

    public ReserveOrderResult create(
            UUID userId,
            OrderDeliveryAddress address,
            String serviceId,
            String key,
            ShippingProvider shipping,
            List<OrderReviewItem> reviewedItems,
            BigDecimal reviewedShippingPrice) {

        if (userId == null || userId.equals(new UUID(0, 0)) || address == null
                || address.cep() == null || address.cep().length() != 8 || !allAsciiDigits(address.cep())
                || !validText(address.street(), 200) || !validText(address.number(), 30)
                || (address.complement() != null && address.complement().trim().length() > 100)
                || !validText(address.neighborhood(), 100) || !validText(address.city(), 100)
                || address.state() == null || address.state().length() != 2 || !STATES.contains(address.state().toUpperCase(Locale.ROOT))
                || !validText(serviceId, 80)
                || key == null || key.length() < 16 || key.length() > 100 || !validKeyChars(key)) {
            throw new IllegalArgumentException("Dados do pedido inválidos.");
        }

        OrderDeliveryAddress normalizedAddress = new OrderDeliveryAddress(
                address.cep(),
                address.street().trim(),
                address.number().trim(),
                address.complement() == null ? null : address.complement().trim(),
                address.neighborhood().trim(),
                address.city().trim(),
                address.state().toUpperCase(Locale.ROOT)
        );
        String normalizedServiceId = serviceId.trim();

        Map<String, Object> requestMap = new LinkedHashMap<>();
        requestMap.put("userId", userId);
        requestMap.put("address", normalizedAddress);
        requestMap.put("serviceId", normalizedServiceId);
        if (reviewedItems != null || reviewedShippingPrice != null) {
            requestMap.put("reviewedItems", reviewedItems);
            requestMap.put("reviewedShippingPrice", reviewedShippingPrice);
        }
        String hash;
        try {
            hash = OrderReservationService.sha256Hex(objectMapper.writeValueAsString(requestMap));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }

        // Phase 1: validations and external shipping quote outside DB transaction
        Order priorPre = orderRepository.findByIdempotencyKey(key).orElse(null);
        if (priorPre != null) {
            return priorPre.getRequestHash().equals(hash)
                    ? new ReserveOrderResult(ReserveOrderOutcome.Replayed, priorPre.getId())
                    : new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
        }
        StoreUser user = userRepository.findById(userId).orElse(null);
        if (user == null || !validText(user.getFullName(), 160) || !validText(user.getPhoneNumber(), 30)
                || user.getEmail() == null || !SIMPLE_EMAIL.matcher(user.getEmail()).matches() || user.getEmail().length() > 254) {
            throw new IllegalArgumentException("Dados da conta incompletos.");
        }

        Cart cartPre = cartRepository.findByUserId(userId).orElse(null);
        if (cartPre == null || !cartPre.getExpiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            return new ReserveOrderResult(ReserveOrderOutcome.EmptyCart, null);
        }
        List<CartItem> cartPreItems = cartItemRepository.findByCartId(cartPre.getId());
        if (cartPreItems.isEmpty()) {
            return new ReserveOrderResult(ReserveOrderOutcome.EmptyCart, null);
        }
        if (reviewedItems != null && !cartMatchesReview(cartPreItems, reviewedItems)) {
            return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
        }

        List<UUID> preIds = cartPreItems.stream().map(CartItem::getProductId).sorted().distinct().toList();
        Map<UUID, Product> preProducts = productRepository.findAllById(preIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        if (!productsValidForCart(cartPreItems, preProducts)) {
            return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
        }

        List<ShippingProvider.ShippingProduct> shippingProducts = cartPreItems.stream().map(i -> {
            Product p = preProducts.get(i.getProductId());
            return new ShippingProvider.ShippingProduct(
                    p.getSku(), p.getWidthCm(), p.getHeightCm(), p.getLengthCm(), p.getWeightKg(), p.getPrice(), i.getQuantity()
            );
        }).toList();

        List<ShippingProvider.ShippingOption> options = shipping.quote(normalizedAddress.cep(), shippingProducts);
        List<ShippingProvider.ShippingOption> matches = options.stream()
                .filter(x -> normalizedServiceId.equals(x.serviceId()))
                .toList();
        if (matches.size() != 1) {
            return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
        }
        ShippingProvider.ShippingOption selected = matches.get(0);
        if (!validText(selected.name(), 200)
                || selected.price() == null
                || selected.price().compareTo(BigDecimal.ZERO) < 0
                || selected.price().compareTo(MAX_TOTAL) > 0
                || selected.price().setScale(2, RoundingMode.HALF_UP).compareTo(selected.price()) != 0
                || selected.deliveryDays() < 0) {
            return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
        }
        if (reviewedShippingPrice != null && selected.price().compareTo(reviewedShippingPrice) != 0) {
            return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
        }

        // Phase 2: short transaction for advisory lock, FOR SHARE revalidation and atomic persist
        try {
            return txTemplate.execute(status -> {
                jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + userId + "', 0))");

                Order prior = orderRepository.findByIdempotencyKey(key).orElse(null);
                if (prior != null) {
                    return prior.getRequestHash().equals(hash)
                            ? new ReserveOrderResult(ReserveOrderOutcome.Replayed, prior.getId())
                            : new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                }

                Cart cart = cartRepository.findByUserId(userId).orElse(null);
                if (cart == null || !cart.getExpiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
                    return new ReserveOrderResult(ReserveOrderOutcome.EmptyCart, null);
                }
                List<CartItem> cartItems = cartItemRepository.findByCartId(cart.getId());
                if (cartItems.isEmpty()) {
                    return new ReserveOrderResult(ReserveOrderOutcome.EmptyCart, null);
                }
                if (reviewedItems != null && !cartMatchesReview(cartItems, reviewedItems)) {
                    return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                }

                List<UUID> ids = cartItems.stream().map(CartItem::getProductId).sorted().distinct().toList();
                jdbcTemplate.query(con -> {
                    var ps = con.prepareStatement("SELECT 1 FROM \"Products\" WHERE \"Id\" = ANY(?) ORDER BY \"Id\" FOR SHARE");
                    Array arr = con.createArrayOf("uuid", ids.toArray());
                    ps.setArray(1, arr);
                    return ps;
                }, rs -> null);

                Map<UUID, Product> products = productRepository.findAllById(ids).stream()
                        .collect(Collectors.toMap(Product::getId, Function.identity()));
                if (!productsValidForCart(cartItems, products)) {
                    return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                }

                // Ensure price/dimensions used in external quote did not change before commit
                if (cartItems.size() != cartPreItems.size()) {
                    return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                }
                for (CartItem i : cartItems) {
                    Product pre = preProducts.get(i.getProductId());
                    Product cur = products.get(i.getProductId());
                    boolean samePreItem = cartPreItems.stream()
                            .anyMatch(ci -> ci.getProductId().equals(i.getProductId()) && ci.getQuantity() == i.getQuantity());
                    if (pre == null || !samePreItem
                            || compareDec(cur.getPrice(), pre.getPrice()) != 0
                            || compareDec(cur.getWeightKg(), pre.getWeightKg()) != 0
                            || compareDec(cur.getHeightCm(), pre.getHeightCm()) != 0
                            || compareDec(cur.getWidthCm(), pre.getWidthCm()) != 0
                            || compareDec(cur.getLengthCm(), pre.getLengthCm()) != 0) {
                        return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                    }
                }

                BigDecimal total = BigDecimal.ZERO;
                for (CartItem i : cartItems) {
                    Product p = products.get(i.getProductId());
                    total = total.add(p.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())));
                }
                if (total.compareTo(MAX_TOTAL) > 0 || total.add(selected.price()).compareTo(MAX_TOTAL) > 0) {
                    return new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
                }

                Order order = new Order();
                order.setCartId(cart.getId());
                order.setBuyerAccountId(userId);
                order.setBuyerName(user.getFullName().trim());
                order.setBuyerEmail(user.getEmail());
                order.setBuyerPhone(user.getPhoneNumber().trim());
                order.setShippingCep(normalizedAddress.cep());
                order.setShippingStreet(normalizedAddress.street());
                order.setShippingNumber(normalizedAddress.number());
                order.setShippingComplement(normalizedAddress.complement());
                order.setShippingNeighborhood(normalizedAddress.neighborhood());
                order.setShippingCity(normalizedAddress.city());
                order.setShippingState(normalizedAddress.state());
                order.setShippingServiceId(selected.serviceId());
                order.setShippingServiceName(selected.name().trim());
                order.setShippingDeliveryDays(selected.deliveryDays());
                order.setShippingTotal(selected.price());
                order.setItemsTotal(total);
                order.setIdempotencyKey(key);
                order.setRequestHash(hash);
                order.setDropshipping(true);

                List<CartItem> sortedItems = cartItems.stream()
                        .sorted(Comparator.comparing(CartItem::getProductId))
                        .toList();
                for (CartItem ci : sortedItems) {
                    Product p = products.get(ci.getProductId());
                    OrderItem oi = new OrderItem();
                    oi.setOrder(order);
                    oi.setProductId(p.getId());
                    oi.setSku(p.getSku());
                    oi.setName(p.getName());
                    oi.setQuantity(ci.getQuantity());
                    oi.setUnitPrice(p.getPrice());
                    order.getItems().add(oi);
                }

                orderRepository.saveAndFlush(order);
                cartItemRepository.deleteAllInBatch(cartItems);
                return new ReserveOrderResult(ReserveOrderOutcome.Created, order.getId());
            });
        } catch (DataIntegrityViolationException ex) {
            if (OrderReservationService.isUniqueViolation(ex)) {
                Order existing = orderRepository.findByIdempotencyKey(key).orElse(null);
                return existing != null && existing.getRequestHash().equals(hash)
                        ? new ReserveOrderResult(ReserveOrderOutcome.Replayed, existing.getId())
                        : new ReserveOrderResult(ReserveOrderOutcome.Conflict, null);
            }
            throw ex;
        }
    }

    private static boolean cartMatchesReview(List<CartItem> cartItems, List<OrderReviewItem> reviewedItems) {
        if (reviewedItems.size() != cartItems.size()) return false;
        long distinctProducts = reviewedItems.stream().map(OrderReviewItem::productId).distinct().count();
        if (distinctProducts != reviewedItems.size()) return false;
        return cartItems.stream().allMatch(i ->
                reviewedItems.stream().anyMatch(r ->
                        Objects.equals(r.productId(), i.getProductId())
                                && r.quantity() == i.getQuantity()
                                && r.unitPrice() != null && i.getReviewedUnitPrice() != null
                                && r.unitPrice().compareTo(i.getReviewedUnitPrice()) == 0
                )
        );
    }

    private static boolean productsValidForCart(List<CartItem> cartItems, Map<UUID, Product> products) {
        long distinct = cartItems.stream().map(CartItem::getProductId).distinct().count();
        if (products.size() != distinct) return false;
        return cartItems.stream().allMatch(i -> {
            Product p = products.get(i.getProductId());
            return p != null
                    && p.isPublished()
                    && !p.isInactive()
                    && i.getReviewedUnitPrice() != null
                    && i.getReviewedUnitPrice().compareTo(p.getPrice()) == 0
                    && p.getPrice().compareTo(BigDecimal.ZERO) > 0
                    && ProductPublicationPolicy.validReference(p.getPriceSourceReference())
                    && i.getQuantity() >= 1 && i.getQuantity() <= 99
                    && isPos(p.getWidthCm()) && isPos(p.getHeightCm()) && isPos(p.getLengthCm()) && isPos(p.getWeightKg());
        });
    }

    private static int compareDec(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        return a.compareTo(b);
    }

    private static boolean isPos(BigDecimal v) {
        return v != null && v.compareTo(BigDecimal.ZERO) > 0;
    }

    private static boolean validText(String v, int max) {
        return v != null && !v.isBlank() && v.trim().length() <= max;
    }

    private static boolean allAsciiDigits(String v) {
        return v.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    private static boolean validKeyChars(String k) {
        return k.chars().allMatch(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_');
    }
}
