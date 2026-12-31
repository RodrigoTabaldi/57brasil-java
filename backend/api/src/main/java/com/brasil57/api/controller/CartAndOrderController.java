package com.brasil57.api.controller;

import com.brasil57.api.security.SameOriginHelper;
import com.brasil57.api.security.UserSessionService;
import com.brasil57.application.ShippingProvider;
import com.brasil57.domain.Cart;
import com.brasil57.domain.CartItem;
import com.brasil57.domain.CartOperation;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderStatus;
import com.brasil57.domain.Product;
import com.brasil57.domain.ProductPublicationPolicy;
import com.brasil57.infrastructure.repository.CartItemRepository;
import com.brasil57.infrastructure.repository.CartOperationRepository;
import com.brasil57.infrastructure.repository.CartRepository;
import com.brasil57.infrastructure.repository.OrderItemRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.service.CustomerOrderService;
import com.brasil57.infrastructure.service.OrderReservationService.OrderDeliveryAddress;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderOutcome;
import com.brasil57.infrastructure.service.OrderReservationService.ReserveOrderResult;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class CartAndOrderController {
    public record AddCartItem(UUID productId, int quantity) {}
    public record UpdateCartItem(int quantity, BigDecimal reviewedUnitPrice) {}
    public record ShippingQuoteRequest(String cep) {}
    public record CreateCustomerOrder(
            OrderDeliveryAddress address,
            String shippingServiceId,
            List<CustomerOrderService.OrderReviewItem> reviewedItems,
            BigDecimal reviewedShippingPrice,
            UUID accountId) {}

    public record CartItemResponse(
            UUID id, UUID productId, String name, String slug, int quantity,
            BigDecimal price, boolean needsReview, boolean isConsultation, boolean productUnavailable) {}
    public record CartResponse(List<CartItemResponse> items, BigDecimal subtotal) {}
    public record OrderSummaryDto(UUID id, OrderStatus status, OffsetDateTime createdAt, BigDecimal itemsTotal) {}
    public record OrderItemDto(UUID productId, String sku, String name, int quantity, BigDecimal unitPrice) {}
    public record OrderDetailDto(
            UUID id, OrderStatus status, String buyerName, String buyerEmail, String buyerPhone,
            String shippingCep, String shippingStreet, String shippingNumber, String shippingComplement,
            String shippingNeighborhood, String shippingCity, String shippingState,
            String shippingServiceId, String shippingServiceName, Integer shippingDeliveryDays,
            BigDecimal itemsTotal, BigDecimal shippingTotal, BigDecimal total,
            OffsetDateTime createdAt, List<OrderItemDto> items) {}

    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final CartOperationRepository cartOperationRepository;
    private final ProductRepository productRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final CustomerOrderService customerOrderService;
    private final UserSessionService sessionService;
    private final ShippingProvider shippingProvider;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate txTemplate;
    private final String environment;

    public CartAndOrderController(
            CartRepository cartRepository,
            CartItemRepository cartItemRepository,
            CartOperationRepository cartOperationRepository,
            ProductRepository productRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            CustomerOrderService customerOrderService,
            UserSessionService sessionService,
            @Nullable ShippingProvider shippingProvider,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager txManager,
            @Value("${brasil57.environment:Production}") String environment) {
        this.cartRepository = cartRepository;
        this.cartItemRepository = cartItemRepository;
        this.cartOperationRepository = cartOperationRepository;
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.customerOrderService = customerOrderService;
        this.sessionService = sessionService;
        this.shippingProvider = shippingProvider;
        this.jdbcTemplate = jdbcTemplate;
        this.txTemplate = new TransactionTemplate(txManager);
        this.environment = environment;
    }

    @GetMapping("/orders/preparation")
    public Map<String, Boolean> orderPreparation() {
        return Map.of("enabled", "Testing".equalsIgnoreCase(environment));
    }

    @GetMapping("/orders")
    public ResponseEntity<?> listOrders(@RequestParam(required = false) Integer page) {
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        if (page != null && (page < 1 || page > 100000)) return ResponseEntity.badRequest().build();
        int currentPage = page != null ? page : 1;
        List<OrderSummaryDto> orders = jdbcTemplate.query("""
                SELECT "Id", "Status", "CreatedAt", "ItemsTotal"
                FROM "Orders"
                WHERE "BuyerAccountId" = ?
                ORDER BY "CreatedAt" DESC, "Id" DESC
                LIMIT 25 OFFSET ?
                """, (rs, rn) -> new OrderSummaryDto(
                rs.getObject("Id", UUID.class),
                OrderStatus.valueOf(rs.getString("Status")),
                rs.getObject("CreatedAt", OffsetDateTime.class),
                rs.getBigDecimal("ItemsTotal")
        ), userId, (currentPage - 1) * 25);
        return ResponseEntity.ok(orders);
    }

    @GetMapping("/orders/{id}")
    public ResponseEntity<?> getOrder(@PathVariable UUID id) {
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        Order order = orderRepository.findByIdAndBuyerAccountId(id, userId).orElse(null);
        if (order == null) return ResponseEntity.notFound().build();
        List<OrderItemDto> items = orderItemRepository.findByOrderIdOrderByProductIdAsc(order.getId()).stream()
                .map(i -> new OrderItemDto(i.getProductId(), i.getSku(), i.getName(), i.getQuantity(), i.getUnitPrice()))
                .toList();
        return ResponseEntity.ok(new OrderDetailDto(
                order.getId(), order.getStatus(), order.getBuyerName(), order.getBuyerEmail(), order.getBuyerPhone(),
                order.getShippingCep(), order.getShippingStreet(), order.getShippingNumber(), order.getShippingComplement(),
                order.getShippingNeighborhood(), order.getShippingCity(), order.getShippingState(),
                order.getShippingServiceId(), order.getShippingServiceName(), order.getShippingDeliveryDays(),
                order.getItemsTotal(), order.getShippingTotal(), order.getItemsTotal().add(order.getShippingTotal()),
                order.getCreatedAt(), items
        ));
    }

    @PostMapping("/orders")
    public ResponseEntity<?> createOrder(@RequestBody CreateCustomerOrder input, HttpServletRequest request) {
        if (!"Testing".equalsIgnoreCase(environment)) {
            return ResponseEntity.notFound().build();
        }
        if (!SameOriginHelper.isSameOrigin(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        if (input != null && input.accountId() != null && !input.accountId().equals(userId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (shippingProvider == null) {
            return GlobalExceptionHandler.problem(HttpStatus.SERVICE_UNAVAILABLE, "Frete não configurado.");
        }
        String key = request.getHeader("Idempotency-Key");
        try {
            ReserveOrderResult result = customerOrderService.create(
                    userId,
                    input != null ? input.address() : null,
                    input != null ? input.shippingServiceId() : null,
                    key != null ? key : "",
                    shippingProvider,
                    input != null ? input.reviewedItems() : null,
                    input != null ? input.reviewedShippingPrice() : null
            );
            return switch (result.outcome()) {
                case Created -> ResponseEntity.created(URI.create("/api/v1/orders/" + result.orderId()))
                        .body(Map.of("id", result.orderId()));
                case Replayed -> ResponseEntity.ok(Map.of("id", result.orderId()));
                default -> ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("message", "Carrinho, produtos ou opção de entrega inválidos, ou chave já utilizada."));
            };
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", "Dados do pedido inválidos."));
        }
    }

    @PostMapping("/checkout/quote")
    public ResponseEntity<?> checkoutQuote(@RequestBody ShippingQuoteRequest input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (input == null || input.cep() == null || input.cep().length() != 8
                || !input.cep().chars().allMatch(Character::isDigit)) {
            return GlobalExceptionHandler.validationProblem(Map.of("cep", List.of("Informe um CEP com oito dígitos.")));
        }
        if (shippingProvider == null) {
            return GlobalExceptionHandler.problem(HttpStatus.SERVICE_UNAVAILABLE, "Frete não configurado.");
        }
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        Cart cart = cartRepository.findByUserId(userId).orElse(null);
        if (cart == null || !cart.getExpiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            return ResponseEntity.badRequest().body(Map.of("message", "Carrinho vazio."));
        }
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        if (items.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Carrinho vazio."));
        }
        List<UUID> productIds = items.stream().map(CartItem::getProductId).distinct().toList();
        Map<UUID, Product> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
        List<ShippingProvider.ShippingProduct> shipProducts = new ArrayList<>();
        for (CartItem ci : items) {
            Product p = products.get(ci.getProductId());
            if (p == null || !p.isPublished() || p.isInactive()
                    || p.getPrice() == null || p.getPrice().compareTo(BigDecimal.ZERO) <= 0
                    || !ProductPublicationPolicy.validReference(p.getPriceSourceReference())
                    || ci.getQuantity() < 1 || ci.getQuantity() > 99
                    || !isPos(p.getWeightKg()) || !isPos(p.getHeightCm()) || !isPos(p.getWidthCm()) || !isPos(p.getLengthCm())) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Revise os produtos, peso e dimensões."));
            }
            shipProducts.add(new ShippingProvider.ShippingProduct(
                    p.getSku(), p.getWidthCm(), p.getHeightCm(), p.getLengthCm(), p.getWeightKg(), p.getPrice(), ci.getQuantity()
            ));
        }
        return ResponseEntity.ok(shippingProvider.quote(input.cep(), shipProducts));
    }

    @GetMapping("/cart")
    public ResponseEntity<?> getCart() {
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        Cart cart = cartRepository.findByUserId(userId).orElse(null);
        if (cart == null || !cart.getExpiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            return ResponseEntity.ok(new CartResponse(List.of(), BigDecimal.ZERO));
        }
        List<CartItem> cartItems = cartItemRepository.findByCartId(cart.getId());
        if (cartItems.isEmpty()) {
            return ResponseEntity.ok(new CartResponse(List.of(), BigDecimal.ZERO));
        }
        List<UUID> productIds = cartItems.stream().map(CartItem::getProductId).distinct().toList();
        Map<UUID, Product> products = productRepository.findAllById(productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        List<CartItemResponse> responses = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (CartItem i : cartItems) {
            Product p = products.get(i.getProductId());
            if (p == null) continue;
            boolean validPriceRef = ProductPublicationPolicy.validReference(p.getPriceSourceReference());
            boolean hasPrice = p.isPublished() && !p.isInactive() && p.getPrice().compareTo(BigDecimal.ZERO) > 0 && validPriceRef;
            BigDecimal price = hasPrice ? p.getPrice() : null;
            boolean needsReview = !hasPrice || i.getReviewedUnitPrice() == null || i.getReviewedUnitPrice().compareTo(p.getPrice()) != 0;
            boolean isConsultation = !p.isInactive() && p.isCatalogVisible() && p.getSku().startsWith("57BR-") && !hasPrice;
            boolean productUnavailable = !hasPrice && (p.isInactive() || !p.isCatalogVisible() || !p.getSku().startsWith("57BR-"));

            if (price != null) {
                subtotal = subtotal.add(price.multiply(BigDecimal.valueOf(i.getQuantity())));
            }
            responses.add(new CartItemResponse(
                    i.getId(), i.getProductId(), p.getName(), p.getSlug(), i.getQuantity(),
                    price, needsReview, isConsultation, productUnavailable
            ));
        }
        return ResponseEntity.ok(new CartResponse(responses, subtotal));
    }

    @PostMapping("/cart/items")
    public ResponseEntity<?> addCartItem(@RequestBody AddCartItem input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null || input.quantity() < 1 || input.quantity() > 99) {
            return GlobalExceptionHandler.validationProblem(Map.of("quantity", List.of("Informe uma quantidade entre 1 e 99.")));
        }
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        String key = request.getHeader("Idempotency-Key");
        if (key == null || key.length() < 16 || key.length() > 100 || !validKeyChars(key)) {
            return GlobalExceptionHandler.validationProblem(Map.of("Idempotency-Key", List.of("Informe uma chave de operação válida.")));
        }

        return txTemplate.execute(status -> {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + userId + "', 0))");
            CartOperation prior = cartOperationRepository.findByUserIdAndKey(userId, key).orElse(null);
            if (prior != null) {
                if (prior.getProductId().equals(input.productId()) && prior.getQuantity() == input.quantity()) {
                    return ResponseEntity.noContent().build();
                }
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Chave já usada para outra operação."));
            }
            Product product = productRepository.findById(input.productId()).orElse(null);
            if (product == null || product.isInactive()
                    || !(CatalogQueryHelper.hasVerifiedPrice(product) || CatalogQueryHelper.isPublicConsultation(product))) {
                return ResponseEntity.notFound().build();
            }

            OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
            Cart cart = cartRepository.findByUserId(userId).orElse(null);
            if (cart == null) {
                cart = new Cart();
                cart.setUserId(userId);
                cart.setExpiresAt(now.plusYears(10));
                cart = cartRepository.saveAndFlush(cart);
            } else if (!cart.getExpiresAt().isAfter(now)) {
                cartItemRepository.deleteByCartId(cart.getId());
                cart.setExpiresAt(now.plusYears(10));
                cartRepository.saveAndFlush(cart);
            }

            CartItem item = cartItemRepository.findByCartIdAndProductId(cart.getId(), input.productId()).orElse(null);
            int quantity = (item != null ? item.getQuantity() : 0) + input.quantity();
            if (quantity > 99) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Quantidade máxima excedida."));
            }
            if (item == null) {
                CartItem created = new CartItem();
                created.setCartId(cart.getId());
                created.setProductId(input.productId());
                created.setQuantity(quantity);
                created.setReviewedUnitPrice(CatalogQueryHelper.hasVerifiedPrice(product) ? product.getPrice() : null);
                cartItemRepository.saveAndFlush(created);
            } else {
                item.setQuantity(quantity);
                cartItemRepository.saveAndFlush(item);
            }

            cartOperationRepository.deleteOlderThan(userId, now.minusDays(7));
            CartOperation op = new CartOperation();
            op.setUserId(userId);
            op.setKey(key);
            op.setProductId(input.productId());
            op.setQuantity(input.quantity());
            cartOperationRepository.saveAndFlush(op);
            return ResponseEntity.noContent().build();
        });
    }

    @DeleteMapping("/cart/items/{itemId}")
    public ResponseEntity<Void> deleteCartItem(@PathVariable UUID itemId, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();

        return txTemplate.execute(status -> {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + userId + "', 0))");
            Cart cart = cartRepository.findByUserId(userId).orElse(null);
            if (cart == null || !cart.getExpiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
                return ResponseEntity.notFound().build();
            }
            CartItem item = cartItemRepository.findByIdAndCartId(itemId, cart.getId()).orElse(null);
            if (item == null) return ResponseEntity.notFound().build();
            cartItemRepository.delete(item);
            cartItemRepository.flush();
            return ResponseEntity.noContent().build();
        });
    }

    @PatchMapping("/cart/items/{itemId}")
    public ResponseEntity<?> updateCartItem(
            @PathVariable UUID itemId,
            @RequestBody UpdateCartItem input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null || input.quantity() < 1 || input.quantity() > 99) {
            return GlobalExceptionHandler.validationProblem(Map.of("quantity", List.of("Informe uma quantidade entre 1 e 99.")));
        }
        UUID userId = sessionService.currentUserId();
        if (userId == null) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();

        return txTemplate.execute(status -> {
            jdbcTemplate.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + userId + "', 0))");
            Cart cart = cartRepository.findByUserId(userId).orElse(null);
            if (cart == null || !cart.getExpiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
                return ResponseEntity.notFound().build();
            }
            CartItem item = cartItemRepository.findByIdAndCartId(itemId, cart.getId()).orElse(null);
            if (item == null) return ResponseEntity.notFound().build();
            Product product = productRepository.findById(item.getProductId()).orElseThrow();

            if (!(CatalogQueryHelper.hasVerifiedPrice(product) || CatalogQueryHelper.isPublicConsultation(product))) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Produto indisponível. Remova-o do carrinho."));
            }
            if (!CatalogQueryHelper.hasVerifiedPrice(product) && input.reviewedUnitPrice() != null) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Preço ainda não disponível."));
            }
            if (input.reviewedUnitPrice() != null && input.reviewedUnitPrice().compareTo(product.getPrice()) != 0) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "O preço mudou novamente. Revise o valor atual."));
            }
            item.setQuantity(input.quantity());
            if (input.reviewedUnitPrice() != null && input.reviewedUnitPrice().compareTo(product.getPrice()) == 0) {
                item.setReviewedUnitPrice(product.getPrice());
            }
            cartItemRepository.saveAndFlush(item);
            return ResponseEntity.noContent().build();
        });
    }

    private static boolean isPos(BigDecimal v) {
        return v != null && v.compareTo(BigDecimal.ZERO) > 0;
    }

    private static boolean validKeyChars(String k) {
        return k.chars().allMatch(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_');
    }
}
