package com.brasil57.api.controller;

import com.brasil57.api.cache.CatalogTaxonomyCache;
import com.brasil57.api.security.SameOriginHelper;
import com.brasil57.api.security.UserSessionService;
import com.brasil57.application.ShippingProvider;
import com.brasil57.domain.ProductPurchaseRequest;
import com.brasil57.infrastructure.repository.ProductPurchaseRequestRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/products")
public class ProductCatalogController {
    public record ProductSummaryDto(UUID id, String name, String slug, String sku, BigDecimal price, String brand, String category, String imageUrl) {}
    public record ProductPageDto(List<ProductSummaryDto> items, int total, int page, int pageSize) {}
    public record ProductFacetOption(String slug, String name, int count) {}
    public record ProductFacetsResult(List<ProductFacetOption> categories, List<ProductFacetOption> brands) {}
    public record ProductImageDto(UUID id, String url, String altText) {}
    public record ProductDetailDto(
            UUID id, String name, String slug, String sku, String manufacturerCode,
            String shortDescription, String description, BigDecimal price, String brand, String brandSlug,
            String category, String categorySlug, BigDecimal weightKg, BigDecimal heightCm,
            BigDecimal widthCm, BigDecimal lengthCm, List<ProductImageDto> images) {}
    public record ProductApplicationDto(String make, String model, String version, int startYear, int endYear, String restriction) {}
    public record ProductShippingQuoteRequest(String cep, int quantity) {}
    public record ProductPurchaseRequestInput(int quantity, String cep, String street, String number, String complement, String neighborhood, String city, String state) {}

    private final JdbcTemplate jdbcTemplate;
    private final CatalogTaxonomyCache cache;
    private final UserSessionService sessionService;
    private final ProductPurchaseRequestRepository purchaseRequestRepository;
    private final ShippingProvider shippingProvider;

    public ProductCatalogController(
            JdbcTemplate jdbcTemplate,
            CatalogTaxonomyCache cache,
            UserSessionService sessionService,
            ProductPurchaseRequestRepository purchaseRequestRepository,
            @Nullable ShippingProvider shippingProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.cache = cache;
        this.sessionService = sessionService;
        this.purchaseRequestRepository = purchaseRequestRepository;
        this.shippingProvider = shippingProvider;
    }

    @GetMapping
    public ResponseEntity<?> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) String vehicleType,
            @RequestParam(required = false) UUID vehicleVersion,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) Integer page) {

        if (!CatalogQueryHelper.validFilters(q, minPrice, maxPrice)) {
            return GlobalExceptionHandler.validationProblem(Map.of("filters", List.of("Busca ou faixa de preço inválida.")));
        }
        if (sort != null && !List.of("name", "price_asc", "price_desc", "newest").contains(sort)) {
            return GlobalExceptionHandler.validationProblem(Map.of("sort", List.of("Ordenação inválida.")));
        }
        int currentPage = Math.clamp(page != null ? page : 1, 1, 10000);

        StringBuilder where = new StringBuilder("WHERE ").append(CatalogQueryHelper.PURCHASABLE_BASE_WHERE);
        List<Object> params = new ArrayList<>();
        CatalogQueryHelper.appendProductFilters(where, params, q, category, brand, vehicleType, vehicleVersion, year, minPrice, maxPrice);

        String fromJoins = """
                FROM "Products" p
                INNER JOIN "Categories" c ON c."Id" = p."CategoryId"
                LEFT JOIN "Categories" pc ON pc."Id" = c."ParentId"
                INNER JOIN "Brands" b ON b."Id" = p."BrandId"
                """;

        Integer totalObj = jdbcTemplate.queryForObject("SELECT COUNT(*) " + fromJoins + where, Integer.class, params.toArray());
        int total = totalObj != null ? totalObj : 0;
        if ((currentPage - 1) * 24 >= total) {
            return ResponseEntity.ok(new ProductPageDto(List.of(), total, currentPage, 24));
        }

        String orderBy = switch (sort != null ? sort : "name") {
            case "price_asc" -> "ORDER BY p.\"Price\" ASC, p.\"Id\" ASC";
            case "price_desc" -> "ORDER BY p.\"Price\" DESC, p.\"Id\" ASC";
            case "newest" -> "ORDER BY p.\"CreatedAt\" DESC, p.\"Id\" ASC";
            default -> "ORDER BY p.\"Name\" ASC, p.\"Id\" ASC";
        };
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(24);
        pageParams.add((currentPage - 1) * 24);

        List<ProductSummaryDto> items = jdbcTemplate.query("""
                SELECT p."Id", p."Name", p."Slug", p."Sku", p."Price",
                       b."Name" AS brand_name, c."Name" AS cat_name,
                       (SELECT pi."Url" FROM "ProductImages" pi WHERE pi."ProductId" = p."Id" ORDER BY pi."SortOrder" ASC LIMIT 1) AS image_url
                """ + fromJoins + where + " " + orderBy + " LIMIT ? OFFSET ?",
                (rs, rowNum) -> new ProductSummaryDto(
                        rs.getObject("Id", UUID.class),
                        rs.getString("Name"),
                        rs.getString("Slug"),
                        rs.getString("Sku"),
                        rs.getBigDecimal("Price"),
                        rs.getString("brand_name"),
                        rs.getString("cat_name"),
                        rs.getString("image_url")
                ),
                pageParams.toArray()
        );
        return ResponseEntity.ok(new ProductPageDto(items, total, currentPage, 24));
    }

    @GetMapping("/facets")
    public ResponseEntity<?> facets(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) String vehicleType,
            @RequestParam(required = false) UUID vehicleVersion,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice) {

        if (!CatalogQueryHelper.validFilters(q, minPrice, maxPrice)) {
            return GlobalExceptionHandler.validationProblem(Map.of("filters", List.of("Busca ou faixa de preço inválida.")));
        }

        boolean isUnfiltered = (q == null || q.isBlank())
                && (category == null || category.isBlank())
                && (brand == null || brand.isBlank())
                && (vehicleType == null || vehicleType.isBlank())
                && vehicleVersion == null && year == null && minPrice == null && maxPrice == null;

        if (!isUnfiltered) {
            return ResponseEntity.ok(loadFacets(q, category, brand, vehicleType, vehicleVersion, year, minPrice, maxPrice));
        }
        ProductFacetsResult result = cache.getOrLoad(
                CatalogTaxonomyCache.PRODUCT_FACETS_ALL_KEY,
                new TypeReference<>() {},
                () -> loadFacets(null, null, null, null, null, null, null, null),
                Duration.ofSeconds(5)
        );
        return ResponseEntity.ok(result);
    }

    private ProductFacetsResult loadFacets(
            String q, String category, String brand, String vehicleType,
            UUID vehicleVersion, Integer year, BigDecimal minPrice, BigDecimal maxPrice) {
        StringBuilder where = new StringBuilder("WHERE ").append(CatalogQueryHelper.PURCHASABLE_BASE_WHERE);
        List<Object> params = new ArrayList<>();
        CatalogQueryHelper.appendProductFilters(where, params, q, category, brand, vehicleType, vehicleVersion, year, minPrice, maxPrice);

        String fromJoins = """
                FROM "Products" p
                INNER JOIN "Categories" c ON c."Id" = p."CategoryId"
                LEFT JOIN "Categories" pc ON pc."Id" = c."ParentId"
                INNER JOIN "Brands" b ON b."Id" = p."BrandId"
                """;

        List<ProductFacetOption> categories = jdbcTemplate.query(
                "SELECT c.\"Slug\", c.\"Name\", COUNT(*) AS cnt " + fromJoins + where + " GROUP BY c.\"Slug\", c.\"Name\" ORDER BY c.\"Name\" ASC",
                (rs, rowNum) -> new ProductFacetOption(rs.getString("Slug"), rs.getString("Name"), rs.getInt("cnt")),
                params.toArray()
        );
        List<ProductFacetOption> brands = jdbcTemplate.query(
                "SELECT b.\"Slug\", b.\"Name\", COUNT(*) AS cnt " + fromJoins + where + " GROUP BY b.\"Slug\", b.\"Name\" ORDER BY b.\"Name\" ASC",
                (rs, rowNum) -> new ProductFacetOption(rs.getString("Slug"), rs.getString("Name"), rs.getInt("cnt")),
                params.toArray()
        );
        return new ProductFacetsResult(categories, brands);
    }

    @GetMapping("/{slug}")
    public ResponseEntity<ProductDetailDto> detail(@PathVariable String slug) {
        List<ProductDetailDto> list = jdbcTemplate.query("""
                SELECT p."Id", p."Name", p."Slug", p."Sku", p."ManufacturerCode",
                       p."ShortDescription", p."Description", p."Price",
                       b."Name" AS brand_name, b."Slug" AS brand_slug,
                       c."Name" AS cat_name, c."Slug" AS cat_slug,
                       p."WeightKg", p."HeightCm", p."WidthCm", p."LengthCm"
                FROM "Products" p
                INNER JOIN "Categories" c ON c."Id" = p."CategoryId"
                INNER JOIN "Brands" b ON b."Id" = p."BrandId"
                WHERE """ + CatalogQueryHelper.PURCHASABLE_BASE_WHERE + """
                  AND p."Slug" = ?
                LIMIT 1
                """, (rs, rowNum) -> {
            UUID id = rs.getObject("Id", UUID.class);
            List<ProductImageDto> imgs = jdbcTemplate.query("""
                    SELECT "Id", "Url", "AltText" FROM "ProductImages" WHERE "ProductId" = ? ORDER BY "SortOrder" ASC
                    """, (irs, rn) -> new ProductImageDto(
                    irs.getObject("Id", UUID.class), irs.getString("Url"), irs.getString("AltText")
            ), id);
            return new ProductDetailDto(
                    id, rs.getString("Name"), rs.getString("Slug"), rs.getString("Sku"),
                    rs.getString("ManufacturerCode"), rs.getString("ShortDescription"), rs.getString("Description"),
                    rs.getBigDecimal("Price"), rs.getString("brand_name"), rs.getString("brand_slug"),
                    rs.getString("cat_name"), rs.getString("cat_slug"),
                    rs.getBigDecimal("WeightKg"), rs.getBigDecimal("HeightCm"),
                    rs.getBigDecimal("WidthCm"), rs.getBigDecimal("LengthCm"), imgs
            );
        }, slug);
        return list.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(list.get(0));
    }

    @GetMapping("/{slug}/applications")
    public List<ProductApplicationDto> applications(@PathVariable String slug) {
        return jdbcTemplate.query("""
                SELECT mk."Name" AS make_name, md."Name" AS model_name, vv."Name" AS version_name,
                       pa."StartYear", pa."EndYear", pa."Restriction"
                FROM "ProductApplications" pa
                INNER JOIN "Products" p ON p."Id" = pa."ProductId"
                INNER JOIN "VehicleVersions" vv ON vv."Id" = pa."VehicleVersionId"
                INNER JOIN "VehicleModels" md ON md."Id" = vv."ModelId"
                INNER JOIN "VehicleMakes" mk ON mk."Id" = md."MakeId"
                WHERE p."Slug" = ? AND p."Published" = true AND p."CompatibilitySourceReference" IS NOT NULL
                ORDER BY mk."Name" ASC, md."Name" ASC
                LIMIT 200
                """, (rs, rowNum) -> new ProductApplicationDto(
                rs.getString("make_name"), rs.getString("model_name"), rs.getString("version_name"),
                rs.getInt("StartYear"), rs.getInt("EndYear"), rs.getString("Restriction")
        ), slug);
    }

    @PostMapping("/{slug}/shipping-quote")
    public ResponseEntity<?> shippingQuote(
            @PathVariable String slug,
            @RequestBody ProductShippingQuoteRequest input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (input == null || input.cep() == null || input.cep().length() != 8
                || !input.cep().chars().allMatch(Character::isDigit)
                || input.quantity() < 1 || input.quantity() > 99) {
            return GlobalExceptionHandler.validationProblem(Map.of("cep", List.of("Informe um CEP com oito dígitos e quantidade entre 1 e 99.")));
        }
        if (shippingProvider == null) {
            return GlobalExceptionHandler.problem(HttpStatus.SERVICE_UNAVAILABLE, "Frete não configurado.");
        }
        record ShipProd(String sku, BigDecimal price, BigDecimal weightKg, BigDecimal heightCm, BigDecimal widthCm, BigDecimal lengthCm) {}
        List<ShipProd> list = jdbcTemplate.query("""
                SELECT p."Sku", p."Price", p."WeightKg", p."HeightCm", p."WidthCm", p."LengthCm"
                FROM "Products" p
                WHERE """ + CatalogQueryHelper.PURCHASABLE_BASE_WHERE + """
                  AND p."Slug" = ?
                LIMIT 1
                """, (rs, rn) -> new ShipProd(
                rs.getString("Sku"), rs.getBigDecimal("Price"), rs.getBigDecimal("WeightKg"),
                rs.getBigDecimal("HeightCm"), rs.getBigDecimal("WidthCm"), rs.getBigDecimal("LengthCm")
        ), slug);
        if (list.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        ShipProd p = list.get(0);
        if (!isPos(p.weightKg()) || !isPos(p.heightCm()) || !isPos(p.widthCm()) || !isPos(p.lengthCm())) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", "Revise disponibilidade, peso e dimensões do produto."));
        }
        List<ShippingProvider.ShippingProduct> items = List.of(
                new ShippingProvider.ShippingProduct(p.sku(), p.widthCm(), p.heightCm(), p.lengthCm(), p.weightKg(), p.price(), input.quantity())
        );
        return ResponseEntity.ok(shippingProvider.quote(input.cep(), items));
    }

    @PostMapping("/{productId}/purchase-requests")
    public ResponseEntity<?> createPurchaseRequest(
            @PathVariable UUID productId,
            @RequestBody ProductPurchaseRequestInput input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        UUID userId = sessionService.currentUserId();
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String cep = input != null && input.cep() != null ? input.cep().replace("-", "").trim() : null;
        if (input == null
                || input.quantity() < 1 || input.quantity() > 99
                || cep == null || cep.length() != 8 || !cep.chars().allMatch(c -> c >= '0' && c <= '9')
                || !validField(input.street(), 200)
                || !validField(input.number(), 30)
                || !validField(input.neighborhood(), 100)
                || !validField(input.city(), 100)
                || input.state() == null || input.state().trim().length() != 2
                || !input.state().trim().chars().allMatch(c -> (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))
                || (input.complement() != null && !input.complement().isEmpty() && !validField(input.complement(), 100))) {
            return GlobalExceptionHandler.validationProblem(Map.of("address", List.of("Informe quantidade e endereço válidos.")));
        }

        Integer exists = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM "Products" WHERE "Id" = ? AND "Inactive" = false AND ("Published" = true OR "CatalogVisible" = true)
                """, Integer.class, productId);
        if (exists == null || exists == 0) {
            return ResponseEntity.notFound().build();
        }

        ProductPurchaseRequest req = new ProductPurchaseRequest();
        req.setUserId(userId);
        req.setProductId(productId);
        req.setQuantity(input.quantity());
        req.setCep(cep);
        req.setStreet(input.street().trim());
        req.setNumber(input.number().trim());
        req.setComplement(input.complement() == null || input.complement().isBlank() ? null : input.complement().trim());
        req.setNeighborhood(input.neighborhood().trim());
        req.setCity(input.city().trim());
        req.setState(input.state().trim().toUpperCase(Locale.ROOT));
        purchaseRequestRepository.saveAndFlush(req);

        return ResponseEntity.accepted().body(Map.of(
                "id", req.getId(),
                "message", "Solicitação registrada; preço e disponibilidade serão confirmados antes da compra."
        ));
    }

    private static boolean validField(String value, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max) return false;
        return value.chars().noneMatch(Character::isISOControl);
    }

    private static boolean isPos(BigDecimal v) {
        return v != null && v.compareTo(BigDecimal.ZERO) > 0;
    }
}
