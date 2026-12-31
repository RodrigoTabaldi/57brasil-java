package com.brasil57.api.controller;

import com.brasil57.api.cache.CatalogTaxonomyCache;
import com.brasil57.api.security.AdminOwner;
import com.brasil57.api.security.SameOriginHelper;
import com.brasil57.api.security.UserSessionService;
import com.brasil57.domain.AuditLog;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderStatus;
import com.brasil57.domain.Product;
import com.brasil57.domain.ProductImage;
import com.brasil57.domain.ProductPublicationPolicy;
import com.brasil57.domain.StoreUser;
import com.brasil57.domain.SupplierConfirmationEvent;
import com.brasil57.domain.SupplierConfirmationPolicy;
import com.brasil57.domain.SupplierStatus;
import com.brasil57.infrastructure.repository.AuditLogRepository;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.InventoryRepository;
import com.brasil57.infrastructure.repository.OrderItemRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.ProductApplicationRepository;
import com.brasil57.infrastructure.repository.ProductImageRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.brasil57.infrastructure.repository.StoreUserRoleRepository;
import com.brasil57.infrastructure.repository.SupplierConfirmationEventRepository;
import com.brasil57.infrastructure.security.TotpService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9]+(?:-[a-z0-9]+)*$");
    private static final BigDecimal MAX_DIMENSION = new BigDecimal("999999");
    private static final Set<String> VALID_FAMILIES = Set.of("carro", "moto", "caminhao");

    public record AdminLogin(String email, String password, String code) {}
    public record AdminMfaCode(String code) {}
    public record AdminCategoryUpdate(String name, Boolean active) {}
    public record AdminCategoryInput(String name, String slug, UUID parentId) {}
    public record AdminBrandInput(String name, String slug) {}
    public record AdminProductInput(
            String name, String slug, String sku, UUID categoryId, UUID brandId,
            BigDecimal price, int stock, boolean published,
            BigDecimal weightKg, BigDecimal heightCm, BigDecimal widthCm, BigDecimal lengthCm,
            String[] vehicleFamilies, String priceSourceReference, String stockSourceReference,
            String compatibilitySourceReference, OffsetDateTime supplierConfirmedAt, String applicationNotes,
            String manufacturerCode, String shortDescription, String description) {}
    public record UpdateProductInput(
            String name, BigDecimal price, Boolean published, String sku, UUID brandId,
            String manufacturerCode, String shortDescription, String description,
            BigDecimal weightKg, BigDecimal heightCm, BigDecimal widthCm, BigDecimal lengthCm,
            String priceSourceReference, String stockSourceReference, String compatibilitySourceReference,
            OffsetDateTime supplierConfirmedAt, String applicationNotes, String[] vehicleFamilies,
            UUID categoryId, String slug) {}
    public record AdminProductImageInput(String url, String altText, int sortOrder) {}
    public record ImageOrderInput(UUID[] imageIds) {}
    public record StockAdjustmentInput(int delta, String sourceReference, String reason) {}
    public record SupplierConfirmationInput(String status, String details) {}

    private final AdminOwner adminOwner;
    private final boolean localAdminWithoutMfa;
    private final StoreUserRepository userRepository;
    private final StoreUserRoleRepository userRoleRepository;
    private final UserSessionService sessionService;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final ProductApplicationRepository productApplicationRepository;
    private final CategoryRepository categoryRepository;
    private final BrandRepository brandRepository;
    private final InventoryRepository inventoryRepository;
    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final SupplierConfirmationEventRepository supplierEventRepository;
    private final AuditLogRepository auditLogRepository;
    private final CatalogTaxonomyCache cache;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate txTemplate;
    private final ObjectMapper objectMapper;

    public AdminController(
            AdminOwner adminOwner,
            @Value("${brasil57.environment:Production}") String environment,
            @Value("${brasil57.admin.local-without-mfa:false}") boolean localWithoutMfa,
            StoreUserRepository userRepository,
            StoreUserRoleRepository userRoleRepository,
            UserSessionService sessionService,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            ProductApplicationRepository productApplicationRepository,
            CategoryRepository categoryRepository,
            BrandRepository brandRepository,
            InventoryRepository inventoryRepository,
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            SupplierConfirmationEventRepository supplierEventRepository,
            AuditLogRepository auditLogRepository,
            CatalogTaxonomyCache cache,
            JdbcTemplate jdbcTemplate,
            PlatformTransactionManager txManager,
            ObjectMapper objectMapper) {
        this.adminOwner = adminOwner;
        this.localAdminWithoutMfa = "Development".equalsIgnoreCase(environment) && localWithoutMfa;
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.sessionService = sessionService;
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.productApplicationRepository = productApplicationRepository;
        this.categoryRepository = categoryRepository;
        this.brandRepository = brandRepository;
        this.inventoryRepository = inventoryRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.supplierEventRepository = supplierEventRepository;
        this.auditLogRepository = auditLogRepository;
        this.cache = cache;
        this.jdbcTemplate = jdbcTemplate;
        this.txTemplate = new TransactionTemplate(txManager);
        this.objectMapper = objectMapper;
    }

    @GetMapping("/identity")
    public ResponseEntity<Void> identity() {
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/session")
    public ResponseEntity<?> login(@RequestBody AdminLogin input, HttpServletRequest request, HttpServletResponse response) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null || isBlank(input.email()) || isBlank(input.password())) {
            return ResponseEntity.badRequest().build();
        }
        if (!adminOwner.matches(input.email().trim())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        StoreUser user = userRepository.findByNormalizedEmail(adminOwner.email().toUpperCase(Locale.ROOT)).orElse(null);
        if (user == null || !userRoleRepository.findRoleNamesByUserId(user.getId()).contains("Administrator")) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!sessionService.checkPasswordWithLockout(user, input.password())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (localAdminWithoutMfa) {
            sessionService.signIn(user, false, false, request, response);
            return ResponseEntity.noContent().build();
        }
        if (!user.isTwoFactorEnabled()) {
            sessionService.ensureAuthenticatorKey(user.getId());
            sessionService.signIn(user, false, true, request, response);
            return ResponseEntity.ok(Map.of("setupRequired", true));
        }
        if (isBlank(input.code())) {
            return ResponseEntity.ok(Map.of("codeRequired", true));
        }
        String key = sessionService.getAuthenticatorKey(user.getId());
        boolean valid = TotpService.verifyCode(key, input.code());
        if (!valid) {
            valid = sessionService.redeemRecoveryCode(user.getId(), input.code());
        }
        if (!valid) {
            sessionService.recordAccessFailed(user);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        sessionService.resetAccessFailedCount(user);
        sessionService.signIn(user, true, false, request, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/mfa/setup")
    public ResponseEntity<?> getMfaSetup() {
        UUID userId = sessionService.currentUserId();
        StoreUser user = userId == null ? null : userRepository.findById(userId).orElse(null);
        if (user == null || user.isTwoFactorEnabled()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        String key = sessionService.getAuthenticatorKey(user.getId());
        if (key == null) return GlobalExceptionHandler.problem(HttpStatus.SERVICE_UNAVAILABLE, "Chave MFA indisponível.");
        return ResponseEntity.ok(Map.of("key", key));
    }

    @PostMapping("/mfa/setup")
    public ResponseEntity<?> confirmMfaSetup(@RequestBody AdminMfaCode input, HttpServletRequest request, HttpServletResponse response) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        UUID userId = sessionService.currentUserId();
        StoreUser user = userId == null ? null : userRepository.findById(userId).orElse(null);
        if (user == null || user.isTwoFactorEnabled()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        String key = sessionService.getAuthenticatorKey(user.getId());
        if (input == null || isBlank(input.code()) || !TotpService.verifyCode(key, input.code())) {
            return ResponseEntity.badRequest().build();
        }
        user.setTwoFactorEnabled(true);
        userRepository.saveAndFlush(user);
        List<String> codes = sessionService.generateNewRecoveryCodes(user.getId(), 8);
        sessionService.signIn(user, true, false, request, response);
        return ResponseEntity.ok(Map.of("recoveryCodes", codes));
    }

    @GetMapping("/session")
    public ResponseEntity<Void> checkSession() {
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/session")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        sessionService.signOut(request, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/dashboard")
    public Map<String, Long> dashboard() {
        return Map.of(
                "products", productRepository.count(),
                "publishedProducts", productRepository.countByPublishedTrue()
        );
    }

    @GetMapping("/overview")
    public Map<String, Long> overview() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Long visitsToday = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(\"Count\"), 0) FROM \"DailyVisits\" WHERE \"Day\" = ?", Long.class, today);
        Long visitsSeven = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(\"Count\"), 0) FROM \"DailyVisits\" WHERE \"Day\" >= ?", Long.class, today.minusDays(6));
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("accounts", userRepository.count());
        m.put("orders", orderRepository.count());
        m.put("pendingOrders", orderRepository.countByStatus(OrderStatus.AwaitingPayment));
        m.put("visitsToday", visitsToday != null ? visitsToday : 0L);
        m.put("visitsSevenDays", visitsSeven != null ? visitsSeven : 0L);
        return m;
    }

    @GetMapping("/accounts")
    public ResponseEntity<?> accounts(@RequestParam(required = false) String q, @RequestParam(required = false) Integer page) {
        int currentPage = Math.clamp(page != null ? page : 1, 1, 100000);
        if (q != null && q.length() > 120) return ResponseEntity.badRequest().build();
        String where = "";
        List<Object> params = new ArrayList<>();
        if (q != null) {
            where = "WHERE \"Email\" ILIKE ? OR \"FullName\" ILIKE ?";
            String pat = "%" + q + "%";
            params.add(pat);
            params.add(pat);
        }
        Integer total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM \"AspNetUsers\" " + where, Integer.class, params.toArray());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(50);
        pageParams.add((currentPage - 1) * 50);
        List<Map<String, Object>> items = jdbcTemplate.query("""
                SELECT "Id", "FullName", "Email", "EmailConfirmed", "LockoutEnd"
                FROM "AspNetUsers"
                """ + where + " ORDER BY \"Email\" ASC, \"Id\" ASC LIMIT ? OFFSET ?", (rs, rn) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getObject("Id", UUID.class));
            row.put("fullName", rs.getString("FullName"));
            row.put("email", rs.getString("Email"));
            row.put("emailConfirmed", rs.getBoolean("EmailConfirmed"));
            row.put("lockoutEnd", rs.getObject("LockoutEnd", OffsetDateTime.class));
            return row;
        }, pageParams.toArray());
        return ResponseEntity.ok(Map.of("total", total != null ? total : 0, "page", currentPage, "pageSize", 50, "items", items));
    }

    @GetMapping("/orders")
    public ResponseEntity<?> orders(
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String supplierStatus) {
        int currentPage = Math.clamp(page != null ? page : 1, 1, 100000);
        if (supplierStatus != null && !supplierStatus.isEmpty()
                && !List.of("Pending", "Confirmed", "Unavailable", "NotRequested").contains(supplierStatus)) {
            return ResponseEntity.badRequest().build();
        }
        if (status != null && !status.isEmpty() && !List.of("paid", "pending", "cancelled").contains(status)) {
            return ResponseEntity.badRequest().build();
        }
        if (q != null && q.length() > 120) return ResponseEntity.badRequest().build();

        StringBuilder where = new StringBuilder("WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (q != null && !q.isBlank()) {
            String term = q.trim();
            UUID parsedId = null;
            try { parsedId = UUID.fromString(term); } catch (Exception ignored) {}
            String pat = CatalogQueryHelper.containsPattern(term);
            if (parsedId != null) {
                where.append("""
                         AND ("Id" = ? OR "BuyerAccountId" = ?
                              OR "BuyerEmail" ILIKE ? ESCAPE '\\'
                              OR ("BuyerName" IS NOT NULL AND "BuyerName" ILIKE ? ESCAPE '\\')
                              OR ("BuyerPhone" IS NOT NULL AND "BuyerPhone" ILIKE ? ESCAPE '\\'))
                        """);
                params.add(parsedId);
                params.add(parsedId);
                params.add(pat);
                params.add(pat);
                params.add(pat);
            } else {
                where.append("""
                         AND ("BuyerEmail" ILIKE ? ESCAPE '\\'
                              OR ("BuyerName" IS NOT NULL AND "BuyerName" ILIKE ? ESCAPE '\\')
                              OR ("BuyerPhone" IS NOT NULL AND "BuyerPhone" ILIKE ? ESCAPE '\\'))
                        """);
                params.add(pat);
                params.add(pat);
                params.add(pat);
            }
        }
        if (supplierStatus != null && !supplierStatus.isEmpty()) {
            where.append(" AND \"SupplierStatus\" = ?");
            params.add(supplierStatus);
        }
        if ("paid".equals(status)) {
            where.append(" AND \"Status\" = 'Paid'");
        } else if ("pending".equals(status)) {
            where.append(" AND \"Status\" = 'AwaitingPayment'");
        } else if ("cancelled".equals(status)) {
            where.append(" AND \"Status\" = 'Cancelled'");
        }

        Integer total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM \"Orders\" " + where, Integer.class, params.toArray());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(25);
        pageParams.add((currentPage - 1) * 25);

        List<UUID> orderIds = jdbcTemplate.query(
                "SELECT \"Id\" FROM \"Orders\" " + where + " ORDER BY \"CreatedAt\" DESC, \"Id\" ASC LIMIT ? OFFSET ?",
                (rs, rn) -> rs.getObject("Id", UUID.class),
                pageParams.toArray()
        );
        Map<UUID, Order> orderMap = orderRepository.findAllById(orderIds).stream()
                .collect(Collectors.toMap(Order::getId, o -> o));

        List<Map<String, Object>> items = new ArrayList<>();
        for (UUID oid : orderIds) {
            Order o = orderMap.get(oid);
            if (o == null) continue;
            List<Map<String, Object>> events = supplierEventRepository.findByOrderIdOrderByCreatedAtDesc(oid).stream().map(e -> {
                Map<String, Object> em = new LinkedHashMap<>();
                em.put("status", e.getStatus().name());
                em.put("actorId", e.getActorId());
                em.put("createdAt", e.getCreatedAt());
                em.put("details", e.getDetails());
                return em;
            }).toList();
            List<Map<String, Object>> oItems = orderItemRepository.findByOrderIdOrderByProductIdAsc(oid).stream().map(i -> {
                Map<String, Object> im = new LinkedHashMap<>();
                im.put("sku", i.getSku());
                im.put("name", i.getName());
                im.put("quantity", i.getQuantity());
                im.put("unitPrice", i.getUnitPrice());
                return im;
            }).toList();

            String statusLabel = switch (o.getStatus()) {
                case Paid -> "paid";
                case Cancelled -> "cancelled";
                default -> "pending";
            };
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", o.getId());
            m.put("status", statusLabel);
            m.put("buyerEmail", o.getBuyerEmail());
            m.put("buyerAccountId", o.getBuyerAccountId());
            m.put("buyerName", o.getBuyerName());
            m.put("buyerPhone", o.getBuyerPhone());
            m.put("shippingAddress", o.getShippingAddress());
            m.put("shippingCep", o.getShippingCep());
            m.put("shippingStreet", o.getShippingStreet());
            m.put("shippingNumber", o.getShippingNumber());
            m.put("shippingComplement", o.getShippingComplement());
            m.put("shippingNeighborhood", o.getShippingNeighborhood());
            m.put("shippingCity", o.getShippingCity());
            m.put("shippingState", o.getShippingState());
            m.put("shippingServiceId", o.getShippingServiceId());
            m.put("shippingServiceName", o.getShippingServiceName());
            m.put("shippingDeliveryDays", o.getShippingDeliveryDays());
            m.put("itemsTotal", o.getItemsTotal());
            m.put("shippingTotal", o.getShippingTotal());
            m.put("total", o.getItemsTotal().add(o.getShippingTotal()));
            m.put("createdAt", o.getCreatedAt());
            m.put("paidAt", o.getPaidAt());
            m.put("supplierStatus", o.getSupplierStatus().name());
            m.put("supplierEvents", events);
            m.put("accountName", o.getBuyerName());
            m.put("items", oItems);
            items.add(m);
        }

        return ResponseEntity.ok(Map.of("total", total != null ? total : 0, "page", currentPage, "pageSize", 25, "items", items));
    }

    @PostMapping("/orders/{id}/supplier-confirmation")
    public ResponseEntity<?> supplierConfirmation(
            @PathVariable UUID id,
            @RequestBody SupplierConfirmationInput input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null
                || !List.of("Pending", "Confirmed", "Unavailable").contains(input.status())
                || isBlank(input.details()) || input.details().trim().length() > 500) {
            return ResponseEntity.badRequest().build();
        }
        SupplierStatus next = SupplierStatus.valueOf(input.status());
        UUID actorId = sessionService.currentUserId();

        return txTemplate.execute(st -> {
            Order order = orderRepository.findById(id).orElse(null);
            if (order == null) return ResponseEntity.notFound().build();
            SupplierStatus current = order.getSupplierStatus();
            if (!SupplierConfirmationPolicy.canTransition(current, next)) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("message", "Transição operacional inválida. Atualize a página."));
            }
            int updated = jdbcTemplate.update("""
                    UPDATE "Orders" SET "SupplierStatus" = ? WHERE "Id" = ? AND "SupplierStatus" = ?
                    """, next.name(), id, current.name());
            if (updated != 1) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("message", "Pedido alterado por outro administrador. Atualize a página."));
            }
            SupplierConfirmationEvent ev = new SupplierConfirmationEvent();
            ev.setOrderId(id);
            ev.setStatus(next);
            ev.setActorId(actorId);
            ev.setDetails(input.details().trim());
            supplierEventRepository.saveAndFlush(ev);
            return ResponseEntity.noContent().build();
        });
    }

    @GetMapping("/part-type-purchase-requests")
    public ResponseEntity<?> partTypePurchaseRequests(@RequestParam(required = false) Integer page) {
        int currentPage = Math.clamp(page != null ? page : 1, 1, 100000);
        Integer total = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM "PartTypePurchaseRequests" r
                INNER JOIN "AspNetUsers" u ON u."Id" = r."UserId"
                """, Integer.class);
        List<Map<String, Object>> items = jdbcTemplate.query("""
                SELECT r."Id", pt."Name", pt."Group", r."Quantity", r."Status", r."CreatedAt", u."FullName", u."Email"
                FROM "PartTypePurchaseRequests" r
                INNER JOIN "PartTypes" pt ON pt."Id" = r."PartTypeId"
                INNER JOIN "AspNetUsers" u ON u."Id" = r."UserId"
                ORDER BY r."CreatedAt" DESC, r."Id" ASC
                LIMIT 25 OFFSET ?
                """, (rs, rn) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getObject("Id", UUID.class));
            m.put("name", rs.getString("Name"));
            m.put("group", rs.getString("Group"));
            m.put("quantity", rs.getInt("Quantity"));
            m.put("status", rs.getString("Status"));
            m.put("createdAt", rs.getObject("CreatedAt", OffsetDateTime.class));
            m.put("fullName", rs.getString("FullName"));
            m.put("email", rs.getString("Email"));
            return m;
        }, (currentPage - 1) * 25);
        return ResponseEntity.ok(Map.of("total", total != null ? total : 0, "page", currentPage, "pageSize", 25, "items", items));
    }

    @GetMapping("/product-purchase-requests")
    public ResponseEntity<?> productPurchaseRequests(@RequestParam(required = false) Integer page) {
        int currentPage = Math.clamp(page != null ? page : 1, 1, 100000);
        Integer total = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM "ProductPurchaseRequests" r
                INNER JOIN "AspNetUsers" u ON u."Id" = r."UserId"
                INNER JOIN "Products" p ON p."Id" = r."ProductId"
                """, Integer.class);
        List<Map<String, Object>> items = jdbcTemplate.query("""
                SELECT r."Id", r."ProductId", p."Name", p."Sku", r."Quantity", r."Status", r."CreatedAt",
                       u."FullName", u."Email", r."Cep", r."Street", r."Number", r."Complement",
                       r."Neighborhood", r."City", r."State"
                FROM "ProductPurchaseRequests" r
                INNER JOIN "AspNetUsers" u ON u."Id" = r."UserId"
                INNER JOIN "Products" p ON p."Id" = r."ProductId"
                ORDER BY r."CreatedAt" DESC, r."Id" ASC
                LIMIT 25 OFFSET ?
                """, (rs, rn) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getObject("Id", UUID.class));
            m.put("productId", rs.getObject("ProductId", UUID.class));
            m.put("name", rs.getString("Name"));
            m.put("sku", rs.getString("Sku"));
            m.put("quantity", rs.getInt("Quantity"));
            m.put("status", rs.getString("Status"));
            m.put("createdAt", rs.getObject("CreatedAt", OffsetDateTime.class));
            m.put("fullName", rs.getString("FullName"));
            m.put("email", rs.getString("Email"));
            m.put("cep", rs.getString("Cep"));
            m.put("street", rs.getString("Street"));
            m.put("number", rs.getString("Number"));
            m.put("complement", rs.getString("Complement"));
            m.put("neighborhood", rs.getString("Neighborhood"));
            m.put("city", rs.getString("City"));
            m.put("state", rs.getString("State"));
            return m;
        }, (currentPage - 1) * 25);
        return ResponseEntity.ok(Map.of("total", total != null ? total : 0, "page", currentPage, "pageSize", 25, "items", items));
    }

    @GetMapping("/products")
    public ResponseEntity<?> listProducts(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page) {
        int currentPage = Math.clamp(page != null ? page : 1, 1, 100000);
        if (status != null && !status.isEmpty() && !List.of("draft", "published", "inactive").contains(status)) {
            return ResponseEntity.badRequest().build();
        }
        StringBuilder where = new StringBuilder("WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if ("draft".equals(status)) where.append(" AND \"Published\" = false AND \"Inactive\" = false");
        else if ("published".equals(status)) where.append(" AND \"Published\" = true");
        else if ("inactive".equals(status)) where.append(" AND \"Inactive\" = true");
        if (q != null && !q.isBlank()) {
            String term = q.trim();
            if (term.length() > 120) return ResponseEntity.badRequest().build();
            where.append(" AND (\"Name\" ILIKE ? OR \"Sku\" ILIKE ?)");
            params.add("%" + term + "%");
            params.add("%" + term + "%");
        }
        Integer total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM \"Products\" " + where, Integer.class, params.toArray());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(50);
        pageParams.add((currentPage - 1) * 50);

        List<UUID> ids = jdbcTemplate.query(
                "SELECT \"Id\" FROM \"Products\" " + where + " ORDER BY \"Name\" ASC, \"Id\" ASC LIMIT ? OFFSET ?",
                (rs, rn) -> rs.getObject("Id", UUID.class),
                pageParams.toArray()
        );
        Map<UUID, Product> prodMap = productRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Product::getId, p -> p));
        Map<UUID, InventoryItem> invMap = inventoryRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(InventoryItem::getProductId, inv -> inv));

        List<Map<String, Object>> items = new ArrayList<>();
        for (UUID pid : ids) {
            Product p = prodMap.get(pid);
            if (p == null) continue;
            List<ProductImage> imgs = productImageRepository.findByProductIdOrderBySortOrderAsc(pid);
            InventoryItem inv = invMap.get(pid);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("name", p.getName());
            m.put("sku", p.getSku());
            m.put("slug", p.getSlug());
            m.put("price", p.getPrice());
            m.put("priceId", p.getPriceId());
            m.put("published", p.isPublished());
            m.put("inactive", p.isInactive());
            m.put("brandId", p.getBrandId());
            m.put("categoryId", p.getCategoryId());
            m.put("manufacturerCode", p.getManufacturerCode());
            m.put("shortDescription", p.getShortDescription());
            m.put("description", p.getDescription());
            m.put("priceSourceReference", p.getPriceSourceReference());
            m.put("stockSourceReference", p.getStockSourceReference());
            m.put("compatibilitySourceReference", p.getCompatibilitySourceReference());
            m.put("vehicleFamilies", p.getVehicleFamilies());
            m.put("supplierConfirmedAt", p.getSupplierConfirmedAt());
            m.put("applicationNotes", p.getApplicationNotes());
            m.put("weightKg", p.getWeightKg());
            m.put("heightCm", p.getHeightCm());
            m.put("widthCm", p.getWidthCm());
            m.put("lengthCm", p.getLengthCm());
            m.put("imageUrl", imgs.isEmpty() ? null : imgs.get(0).getUrl());
            m.put("images", imgs.stream().map(img -> Map.of(
                    "id", img.getId(), "url", img.getUrl(), "altText", img.getAltText(), "sortOrder", img.getSortOrder()
            )).toList());
            m.put("available", inv != null ? inv.getAvailable() : 0);
            items.add(m);
        }
        return ResponseEntity.ok(Map.of("items", items, "total", total != null ? total : 0, "page", currentPage, "pageSize", 50));
    }

    @GetMapping("/categories")
    public List<Map<String, Object>> listCategories(@RequestParam(required = false) String q) {
        String sql = q == null
                ? "SELECT \"Id\", \"Name\", \"Slug\", \"Active\" FROM \"Categories\" ORDER BY \"Name\" ASC"
                : "SELECT \"Id\", \"Name\", \"Slug\", \"Active\" FROM \"Categories\" WHERE \"Name\" ILIKE ? ORDER BY \"Name\" ASC";
        Object[] args = q == null ? new Object[0] : new Object[]{"%" + q + "%"};
        return jdbcTemplate.query(sql, (rs, rn) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getObject("Id", UUID.class));
            m.put("name", rs.getString("Name"));
            m.put("slug", rs.getString("Slug"));
            m.put("active", rs.getBoolean("Active"));
            return m;
        }, args);
    }

    @PatchMapping("/categories/{id}")
    public ResponseEntity<Void> updateCategory(@PathVariable UUID id, @RequestBody AdminCategoryUpdate input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request) || (input != null && input.name() != null && !validName(input.name()))) {
            return ResponseEntity.badRequest().build();
        }
        Category category = categoryRepository.findById(id).orElse(null);
        if (category == null) return ResponseEntity.notFound().build();
        if (input != null && input.name() != null) category.setName(input.name().trim());
        if (input != null && input.active() != null) category.setActive(input.active());
        txTemplate.executeWithoutResult(s -> {
            categoryRepository.saveAndFlush(category);
            audit("update", "category", id, null);
        });
        cache.invalidate(CatalogTaxonomyCache.CATEGORIES_KEY);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/categories")
    public ResponseEntity<?> createCategory(@RequestBody AdminCategoryInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null || !validName(input.name()) || !validSlug(input.slug(), 140)) {
            return ResponseEntity.badRequest().build();
        }
        Category category = new Category();
        category.setName(input.name().trim());
        category.setSlug(input.slug().trim());
        category.setParentId(input.parentId());
        try {
            txTemplate.executeWithoutResult(s -> {
                categoryRepository.saveAndFlush(category);
                audit("create", "category", category.getId(), null);
            });
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Categoria duplicada ou hierarquia inválida."));
        }
        cache.invalidate(CatalogTaxonomyCache.CATEGORIES_KEY);
        return ResponseEntity.created(URI.create("/api/v1/categories")).body(Map.of("id", category.getId()));
    }

    @PostMapping("/brands")
    public ResponseEntity<?> createBrand(@RequestBody AdminBrandInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null || !validName(input.name()) || !validSlug(input.slug(), 140)) {
            return ResponseEntity.badRequest().build();
        }
        Brand brand = new Brand();
        brand.setName(input.name().trim());
        brand.setSlug(input.slug().trim());
        try {
            txTemplate.executeWithoutResult(s -> {
                brandRepository.saveAndFlush(brand);
                audit("create", "brand", brand.getId(), null);
            });
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Marca duplicada."));
        }
        cache.invalidate(CatalogTaxonomyCache.BRANDS_KEY);
        return ResponseEntity.created(URI.create("/api/v1/brands")).body(Map.of("id", brand.getId()));
    }

    @PostMapping("/products")
    public ResponseEntity<?> createProduct(@RequestBody AdminProductInput input, HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null
                || !validName(input.name())
                || !validSlug(input.slug(), 180)
                || isBlank(input.sku()) || input.sku().trim().length() > 80
                || !ProductPublicationPolicy.validPrice(input.price())
                || input.stock() < 0
                || invalidDim(input.weightKg()) || invalidDim(input.heightCm())
                || invalidDim(input.widthCm()) || invalidDim(input.lengthCm())) {
            return ResponseEntity.badRequest().build();
        }
        if (input.vehicleFamilies() != null && Arrays.stream(input.vehicleFamilies()).anyMatch(f -> !VALID_FAMILIES.contains(f))) {
            return ResponseEntity.badRequest().build();
        }
        if ((input.manufacturerCode() != null && input.manufacturerCode().trim().length() > 100)
                || (input.shortDescription() != null && input.shortDescription().length() > 1000)
                || (input.description() != null && input.description().length() > 10000)) {
            return ResponseEntity.badRequest().build();
        }
        boolean hasFamilies = input.vehicleFamilies() != null && input.vehicleFamilies().length > 0;
        if ((hasFamilies || !isBlank(input.applicationNotes()))
                && !ProductPublicationPolicy.validReference(input.compatibilitySourceReference())) {
            return ResponseEntity.badRequest().build();
        }

        Product product = new Product();
        product.setName(input.name().trim());
        product.setSlug(input.slug().trim());
        product.setSku(input.sku().trim());
        product.setCategoryId(input.categoryId());
        product.setBrandId(input.brandId());
        product.setPrice(input.price());
        product.setPriceSourceReference(refOrNull(input.priceSourceReference()));
        product.setStockSourceReference(refOrNull(input.stockSourceReference()));
        product.setCompatibilitySourceReference(refOrNull(input.compatibilitySourceReference()));
        product.setWeightKg(input.weightKg());
        product.setHeightCm(input.heightCm());
        product.setWidthCm(input.widthCm());
        product.setLengthCm(input.lengthCm());
        product.setPublished(input.published());
        product.setCatalogVisible(false);
        product.setShortDescription(input.shortDescription() == null ? null : input.shortDescription().trim());
        product.setDescription(input.description() == null ? null : input.description().trim());
        product.setManufacturerCode(input.manufacturerCode() == null ? null : input.manufacturerCode().trim());
        product.setVehicleFamilies(input.vehicleFamilies() == null ? new String[0]
                : Arrays.stream(input.vehicleFamilies()).distinct().toArray(String[]::new));
        product.setSupplierConfirmedAt(input.supplierConfirmedAt());
        product.setApplicationNotes(input.applicationNotes() == null ? null : input.applicationNotes().trim());

        InventoryItem inv = new InventoryItem();
        inv.setOnHand(input.stock());
        product.setInventory(inv);

        if ((product.getApplicationNotes() != null && product.getApplicationNotes().length() > 500)
                || (product.getSupplierConfirmedAt() != null && product.getSupplierConfirmedAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC)))
                || !validOptionalRef(product.getPriceSourceReference())
                || !validOptionalRef(product.getStockSourceReference())
                || !validOptionalRef(product.getCompatibilitySourceReference())) {
            return ResponseEntity.badRequest().build();
        }

        if (product.isPublished()) {
            Brand brand = brandRepository.findById(product.getBrandId()).orElse(null);
            if (brand == null || !ProductPublicationPolicy.canPublish(product, brand.getSlug())) {
                return GlobalExceptionHandler.validationProblem(Map.of("product", List.of(
                        "Cadastre preço, marca real, peso, dimensões e referências dos documentos antes de publicar a venda.")));
            }
        }

        try {
            txTemplate.executeWithoutResult(s -> {
                productRepository.saveAndFlush(product);
                audit("create", "product", product.getId(), productEvidenceSnapshot(product));
            });
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "SKU ou slug duplicado, ou categoria e marca inválidas."));
        }
        return ResponseEntity.created(URI.create("/api/v1/products/" + product.getSlug()))
                .body(Map.of("id", product.getId(), "priceId", product.getPriceId()));
    }

    @PostMapping("/products/{productId}/images")
    public ResponseEntity<?> addImage(
            @PathVariable UUID productId,
            @RequestBody AdminProductImageInput input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        URI uri = null;
        try {
            if (input != null && input.url() != null) uri = URI.create(input.url());
        } catch (Exception ignored) {}
        if (input == null || uri == null || !uri.isAbsolute() || !"https".equalsIgnoreCase(uri.getScheme())
                || input.url().length() > 500 || !validName(input.altText())
                || input.sortOrder() < 0 || input.sortOrder() > 1000) {
            return GlobalExceptionHandler.validationProblem(Map.of("image", List.of("Informe URL HTTPS, texto alternativo e ordem válidos.")));
        }
        if (!productRepository.existsById(productId)) return ResponseEntity.notFound().build();

        ProductImage img = new ProductImage();
        img.setProductId(productId);
        img.setUrl(input.url());
        img.setAltText(input.altText().trim());
        img.setSortOrder(input.sortOrder());
        txTemplate.executeWithoutResult(s -> {
            productImageRepository.saveAndFlush(img);
            audit("add_image", "product", productId, null);
        });
        return ResponseEntity.created(URI.create("/api/v1/admin/products/" + productId + "/images/" + img.getId()))
                .body(Map.of("id", img.getId()));
    }

    @PutMapping("/products/{productId}/images/order")
    public ResponseEntity<?> reorderImages(
            @PathVariable UUID productId,
            @RequestBody ImageOrderInput input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null || input.imageIds() == null || input.imageIds().length > 100
                || new HashSet<>(Arrays.asList(input.imageIds())).size() != input.imageIds().length) {
            return GlobalExceptionHandler.validationProblem(Map.of("images", List.of("Informe cada imagem uma única vez.")));
        }
        if (!productRepository.existsById(productId)) return ResponseEntity.notFound().build();
        List<ProductImage> images = productImageRepository.findByProductIdOrderBySortOrderAsc(productId);
        Set<UUID> requested = new HashSet<>(Arrays.asList(input.imageIds()));
        if (images.size() != input.imageIds().length || images.stream().anyMatch(x -> !requested.contains(x.getId()))) {
            return GlobalExceptionHandler.validationProblem(Map.of("images", List.of("A lista deve conter todas as imagens atuais do produto.")));
        }
        txTemplate.executeWithoutResult(s -> {
            Map<UUID, ProductImage> map = images.stream().collect(Collectors.toMap(ProductImage::getId, x -> x));
            for (int i = 0; i < input.imageIds().length; i++) {
                ProductImage img = map.get(input.imageIds()[i]);
                img.setSortOrder(i);
                productImageRepository.save(img);
            }
            productImageRepository.flush();
            audit("reorder_images", "product", productId, toJson(input.imageIds()));
        });
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/products/{productId}/images/{imageId}")
    public ResponseEntity<Void> deleteImage(
            @PathVariable UUID productId,
            @PathVariable UUID imageId,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        ProductImage img = productImageRepository.findByIdAndProductId(imageId, productId).orElse(null);
        if (img == null) return ResponseEntity.notFound().build();
        txTemplate.executeWithoutResult(s -> {
            productImageRepository.delete(img);
            productImageRepository.flush();
            audit("remove_image", "product", productId, toJson(Map.of("id", img.getId(), "url", img.getUrl())));
        });
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/products/{productId}")
    public ResponseEntity<?> updateProduct(
            @PathVariable UUID productId,
            @RequestBody UpdateProductInput input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null) return ResponseEntity.badRequest().build();
        if (input.name() != null && !validName(input.name())) return ResponseEntity.badRequest().build();
        if (input.slug() != null && !validSlug(input.slug(), 180)) {
            return GlobalExceptionHandler.validationProblem(Map.of("slug", List.of("Use letras minúsculas, números e hífens no slug.")));
        }
        if (input.price() != null && !ProductPublicationPolicy.validPrice(input.price())) return ResponseEntity.badRequest().build();
        if (input.sku() != null && (input.sku().isBlank() || input.sku().length() > 80)) return ResponseEntity.badRequest().build();
        if (invalidDim(input.weightKg()) || invalidDim(input.heightCm()) || invalidDim(input.widthCm()) || invalidDim(input.lengthCm())) {
            return ResponseEntity.badRequest().build();
        }
        if ((input.manufacturerCode() != null && input.manufacturerCode().trim().length() > 100)
                || (input.shortDescription() != null && input.shortDescription().length() > 1000)
                || (input.description() != null && input.description().length() > 10000)) {
            return ResponseEntity.badRequest().build();
        }

        Product product = productRepository.findById(productId).orElse(null);
        if (product == null) return ResponseEntity.notFound().build();
        Brand brand = brandRepository.findById(product.getBrandId()).orElseThrow();

        BigDecimal previousPrice = product.getPrice();
        boolean previouslyPublished = product.isPublished();

        if (input.name() != null) product.setName(input.name().trim());
        if (input.slug() != null) product.setSlug(input.slug());
        if (input.sku() != null) product.setSku(input.sku().trim());
        if (input.manufacturerCode() != null) product.setManufacturerCode(input.manufacturerCode().trim());
        if (input.shortDescription() != null) product.setShortDescription(input.shortDescription().trim());
        if (input.description() != null) product.setDescription(input.description().trim());
        if (input.categoryId() != null) {
            if (!categoryRepository.existsById(input.categoryId())) return ResponseEntity.badRequest().build();
            product.setCategoryId(input.categoryId());
        }
        if (input.brandId() != null) {
            brand = brandRepository.findById(input.brandId()).orElse(null);
            if (brand == null) return ResponseEntity.badRequest().body(Map.of("message", "Marca inválida."));
            product.setBrandId(brand.getId());
        }
        if (input.price() != null && input.price().compareTo(product.getPrice()) != 0 && input.priceSourceReference() == null) {
            product.setPriceSourceReference(null);
        }
        if (input.price() != null) product.setPrice(input.price());
        if (input.priceSourceReference() != null) product.setPriceSourceReference(refOrNull(input.priceSourceReference()));
        if (input.stockSourceReference() != null) product.setStockSourceReference(refOrNull(input.stockSourceReference()));
        if (input.compatibilitySourceReference() != null) product.setCompatibilitySourceReference(refOrNull(input.compatibilitySourceReference()));

        if (input.vehicleFamilies() != null) {
            if (Arrays.stream(input.vehicleFamilies()).anyMatch(f -> !VALID_FAMILIES.contains(f))) {
                return ResponseEntity.badRequest().build();
            }
            if (input.vehicleFamilies().length > 0 && !ProductPublicationPolicy.validReference(product.getCompatibilitySourceReference())) {
                return GlobalExceptionHandler.validationProblem(Map.of("vehicleFamilies", List.of("Informe o documento que confirma as aplicações veiculares.")));
            }
            product.setVehicleFamilies(Arrays.stream(input.vehicleFamilies()).distinct().toArray(String[]::new));
        }
        if (!validOptionalRef(product.getPriceSourceReference())
                || !validOptionalRef(product.getStockSourceReference())
                || !validOptionalRef(product.getCompatibilitySourceReference())) {
            return ResponseEntity.badRequest().build();
        }
        if (input.applicationNotes() != null) product.setApplicationNotes(input.applicationNotes().trim());
        if (input.supplierConfirmedAt() != null) product.setSupplierConfirmedAt(input.supplierConfirmedAt());
        if ((product.getApplicationNotes() != null && product.getApplicationNotes().length() > 500)
                || (product.getSupplierConfirmedAt() != null && product.getSupplierConfirmedAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC)))) {
            return ResponseEntity.badRequest().build();
        }
        if (!isBlank(product.getApplicationNotes()) && !ProductPublicationPolicy.validReference(product.getCompatibilitySourceReference())) {
            return GlobalExceptionHandler.validationProblem(Map.of("applicationNotes", List.of("Informe o documento que confirma a aplicação veicular.")));
        }
        if (input.weightKg() != null) product.setWeightKg(input.weightKg());
        if (input.heightCm() != null) product.setHeightCm(input.heightCm());
        if (input.widthCm() != null) product.setWidthCm(input.widthCm());
        if (input.lengthCm() != null) product.setLengthCm(input.lengthCm());

        boolean targetPublished = input.published() != null ? input.published() : product.isPublished();
        boolean hasApplications = targetPublished && productApplicationRepository.existsByProductId(product.getId());
        if (targetPublished && !ProductPublicationPolicy.canPublish(product, brand.getSlug(), hasApplications)) {
            return GlobalExceptionHandler.validationProblem(Map.of("product", List.of(
                    "Cadastre preço, marca real, peso, dimensões e referências dos documentos antes de publicar a venda.")));
        }
        if (input.published() != null) {
            product.setPublished(input.published());
            product.setInactive(!input.published());
            if (!input.published()) {
                product.setCatalogVisible(false);
            }
        }

        try {
            txTemplate.executeWithoutResult(s -> {
                productRepository.saveAndFlush(product);
                audit("update", "product", product.getId(), productEvidenceSnapshot(product));
                if (previousPrice.compareTo(product.getPrice()) != 0) {
                    Map<String, Object> priceSnap = new LinkedHashMap<>();
                    priceSnap.put("Before", previousPrice);
                    priceSnap.put("After", product.getPrice());
                    priceSnap.put("PriceSourceReference", product.getPriceSourceReference());
                    audit("update_price", "product", product.getId(), toJson(priceSnap));
                }
                if (previouslyPublished != product.isPublished()) {
                    audit("update_status", "product", product.getId(), toJson(Map.of("Before", previouslyPublished, "After", product.isPublished())));
                }
            });
        } catch (DataIntegrityViolationException ex) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "SKU duplicado ou dados inválidos."));
        }
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/inventory/{productId}/adjustments")
    public ResponseEntity<?> adjustInventory(
            @PathVariable UUID productId,
            @RequestBody StockAdjustmentInput input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        if (input == null || input.delta() == 0 || input.delta() < -100000 || input.delta() > 100000
                || !ProductPublicationPolicy.validReference(input.sourceReference())
                || isBlank(input.reason()) || input.reason().trim().length() > 500) {
            return ResponseEntity.badRequest().build();
        }
        return txTemplate.execute(s -> {
            int changed = inventoryRepository.adjustOnHand(productId, input.delta());
            if (changed == 0) {
                return ResponseEntity.status(HttpStatus.CONFLICT)
                        .body(Map.of("message", "Produto inexistente ou ajuste incompatível com o estoque reservado."));
            }
            jdbcTemplate.update("UPDATE \"Products\" SET \"StockSourceReference\" = ? WHERE \"Id\" = ?",
                    input.sourceReference().trim(), productId);
            String sign = input.delta() > 0 ? "+" + input.delta() : String.valueOf(input.delta());
            Map<String, Object> snap = new LinkedHashMap<>();
            snap.put("Delta", input.delta());
            snap.put("SourceReference", input.sourceReference().trim());
            snap.put("Reason", input.reason().trim());
            audit("stock_adjust_" + sign, "product", productId, toJson(snap));
            return ResponseEntity.noContent().build();
        });
    }

    private void audit(String action, String entity, UUID entityId, String evidenceSnapshot) {
        UUID actorId = sessionService.currentUserId();
        if (actorId == null) throw new IllegalStateException("Identidade administrativa ausente.");
        AuditLog log = new AuditLog();
        log.setActorId(actorId);
        log.setAction(action);
        log.setEntity(entity);
        log.setEntityId(entityId);
        log.setEvidenceSnapshot(evidenceSnapshot);
        auditLogRepository.saveAndFlush(log);
    }

    private String productEvidenceSnapshot(Product p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("PriceId", p.getPriceId());
        m.put("Price", p.getPrice());
        m.put("PriceSourceReference", p.getPriceSourceReference());
        m.put("StockSourceReference", p.getStockSourceReference());
        m.put("CompatibilitySourceReference", p.getCompatibilitySourceReference());
        m.put("SupplierConfirmedAt", p.getSupplierConfirmedAt());
        m.put("ApplicationNotes", p.getApplicationNotes());
        m.put("VehicleFamilies", p.getVehicleFamilies());
        m.put("Published", p.isPublished());
        return toJson(m);
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String refOrNull(String v) {
        return (v == null || v.isBlank()) ? null : v.trim();
    }

    private static boolean validName(String v) {
        return v != null && !v.isBlank() && v.trim().length() <= 120;
    }

    private static boolean validOptionalRef(String v) {
        return v == null || ProductPublicationPolicy.validReference(v);
    }

    private static boolean validSlug(String v, int max) {
        return v != null && v.length() <= max && SLUG_PATTERN.matcher(v).matches();
    }

    private static boolean invalidDim(BigDecimal v) {
        return v != null && (v.compareTo(BigDecimal.ZERO) < 0 || v.compareTo(MAX_DIMENSION) > 0);
    }

    private static boolean isBlank(String v) {
        return v == null || v.isBlank();
    }
}
