package com.brasil57.api.controller;

import com.brasil57.api.cache.CatalogTaxonomyCache;
import com.brasil57.infrastructure.db.CatalogReadRouter;
import com.fasterxml.jackson.core.type.TypeReference;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog-items")
public class CatalogDiscoveryController {
    private static final Duration DISCOVERY_TTL = Duration.ofSeconds(5);

    public record CatalogDiscoveryItem(
            UUID id, String name, String slug, String group, String groupSlug,
            String category, String categorySlug, String imageUrl, String brand) {}

    public record CatalogDiscoveryPage(
            List<CatalogDiscoveryItem> items, int total, int page, int pageSize, String vehicleTypeApplied) {}

    public record CatalogGroupOption(String name, String slug, int count) {}

    public record CatalogCategoryOption(String name, String slug, String groupSlug, int count) {}

    public record CatalogDiscoveryDetail(
            UUID id, String name, String slug, String group, String groupSlug,
            String category, String categorySlug, String imageUrl, String sku,
            String manufacturerCode, String brand, String vehicleMake, String vehicleMakeSlug,
            String shortDescription, String description) {}

    private final JdbcTemplate jdbcTemplate;
    private final CatalogReadRouter readRouter;
    private final CatalogTaxonomyCache cache;

    public CatalogDiscoveryController(JdbcTemplate jdbcTemplate, CatalogReadRouter readRouter, CatalogTaxonomyCache cache) {
        this.jdbcTemplate = jdbcTemplate;
        this.readRouter = readRouter;
        this.cache = cache;
    }

    @GetMapping
    public ResponseEntity<CatalogDiscoveryPage> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String group,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) String make,
            @RequestParam(required = false) String vehicleType,
            @RequestParam(required = false) String side,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) Integer page) {

        String effectiveGroup = (group != null && !group.isBlank()) ? group : category;
        if ((q != null && q.length() > 120)
                || (effectiveGroup != null && effectiveGroup.length() > 120)
                || (brand != null && brand.length() > 140)
                || (make != null && make.length() > 80)) {
            return ResponseEntity.badRequest().build();
        }
        if (vehicleType != null && !List.of("carro", "moto", "caminhao").contains(vehicleType)) {
            return ResponseEntity.badRequest().build();
        }
        if (side != null && !side.isEmpty() && !List.of("direito", "esquerdo", "kit").contains(side)) {
            return ResponseEntity.badRequest().build();
        }
        int currentPage = Math.clamp(page != null ? page : 1, 1, 10000);

        if (vehicleType != null) {
            return ResponseEntity.ok(readCatalog(q, effectiveGroup, brand, make, vehicleType, side, sort, currentPage));
        }
        if ((q != null && !q.isBlank()) || currentPage > 20) {
            return ResponseEntity.ok(readRouter.read(() ->
                    readCatalog(q, effectiveGroup, brand, make, null, side, sort, currentPage)));
        }
        String cacheKey = CatalogTaxonomyCache.discoveryPageKey(null, effectiveGroup, brand, make, currentPage, side, sort);
        CatalogDiscoveryPage result = cache.getOrLoad(
                cacheKey,
                new TypeReference<>() {},
                () -> readRouter.read(() -> readCatalog(null, effectiveGroup, brand, make, null, side, sort, currentPage)),
                DISCOVERY_TTL
        );
        return ResponseEntity.ok(result);
    }

    private CatalogDiscoveryPage readCatalog(
            String q, String effectiveGroup, String brand, String make,
            String vehicleType, String side, String sort, int currentPage) {
        StringBuilder where = new StringBuilder("WHERE ").append(CatalogQueryHelper.DISCOVERY_BASE_WHERE);
        List<Object> params = new ArrayList<>();

        if (q != null && !q.isBlank()) {
            String pattern = CatalogQueryHelper.containsPattern(q);
            where.append("""
                     AND (
                        p."Name" ILIKE ? ESCAPE '\\'
                        OR p."Sku" ILIKE ? ESCAPE '\\'
                        OR b."Name" ILIKE ? ESCAPE '\\'
                        OR (p."VehicleMake" IS NOT NULL AND p."VehicleMake" ILIKE ? ESCAPE '\\')
                        OR (p."ManufacturerCode" IS NOT NULL AND p."ManufacturerCode" ILIKE ? ESCAPE '\\')
                    )
                    """);
            for (int i = 0; i < 5; i++) params.add(pattern);
        }
        if ("suspensao-e-direcao".equals(effectiveGroup)) {
            where.append("""
                     AND (c."Slug" IN ('suspensao-e-direcao','suspensao','direcao')
                          OR (pc."Slug" IS NOT NULL AND pc."Slug" IN ('suspensao-e-direcao','suspensao','direcao')))
                    """);
        } else if ("pneus-e-rodas".equals(effectiveGroup)) {
            where.append("""
                     AND (c."Slug" IN ('pneus-e-rodas','pneus')
                          OR (pc."Slug" IS NOT NULL AND pc."Slug" IN ('pneus-e-rodas','pneus')))
                    """);
        } else if (effectiveGroup != null && !effectiveGroup.isBlank()) {
            where.append(" AND (c.\"Slug\" = ? OR (pc.\"Slug\" IS NOT NULL AND pc.\"Slug\" = ?))");
            params.add(effectiveGroup);
            params.add(effectiveGroup);
        }
        if (brand != null && !brand.isBlank()) {
            where.append(" AND b.\"Slug\" = ?");
            params.add(brand);
        }
        if (make != null && !make.isBlank()) {
            where.append(" AND p.\"VehicleMakeSlug\" = ?");
            params.add(make);
        }
        if ("direito".equals(side)) {
            where.append(" AND (p.\"Name\" ILIKE '%Lado Direito%' ESCAPE '\\' OR p.\"Name\" ILIKE '%Direita%' ESCAPE '\\')");
        } else if ("esquerdo".equals(side)) {
            where.append(" AND (p.\"Name\" ILIKE '%Lado Esquerdo%' ESCAPE '\\' OR p.\"Name\" ILIKE '%Esquerda%' ESCAPE '\\')");
        } else if ("kit".equals(side)) {
            where.append(" AND (p.\"Name\" ILIKE '%Kit%' ESCAPE '\\' OR p.\"Name\" ILIKE '%Par %' ESCAPE '\\')");
        }
        if (vehicleType != null) {
            where.append("""
                     AND p."CompatibilitySourceReference" IS NOT NULL
                     AND length(trim(p."CompatibilitySourceReference")) >= 5
                     AND p."VehicleFamilies" @> ARRAY[?]::text[]
                    """);
            params.add(vehicleType);
        }

        String fromJoins = """
                FROM "Products" p
                INNER JOIN "Categories" c ON c."Id" = p."CategoryId"
                LEFT JOIN "Categories" pc ON pc."Id" = c."ParentId"
                INNER JOIN "Brands" b ON b."Id" = p."BrandId"
                """;

        Integer totalObj = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) " + fromJoins + where,
                Integer.class,
                params.toArray()
        );
        int total = totalObj != null ? totalObj : 0;
        if ((currentPage - 1) * 24 >= total) {
            return new CatalogDiscoveryPage(List.of(), total, currentPage, 24, vehicleType);
        }

        String orderBy = "sku".equals(sort) ? "ORDER BY p.\"Sku\" ASC" : "ORDER BY p.\"Name\" ASC, p.\"Sku\" ASC";
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(24);
        pageParams.add((currentPage - 1) * 24);

        String selectSql = """
                SELECT p."Id", p."Name", p."Slug",
                       COALESCE(pc."Name", c."Name") AS grp_name,
                       COALESCE(pc."Slug", c."Slug") AS grp_slug,
                       c."Name" AS cat_name,
                       c."Slug" AS cat_slug,
                       (SELECT pi."Url" FROM "ProductImages" pi WHERE pi."ProductId" = p."Id" ORDER BY pi."SortOrder" ASC LIMIT 1) AS image_url,
                       b."Name" AS brand_name
                """ + fromJoins + where + " " + orderBy + " LIMIT ? OFFSET ?";

        List<CatalogDiscoveryItem> items = jdbcTemplate.query(selectSql, (rs, rowNum) -> new CatalogDiscoveryItem(
                rs.getObject("Id", UUID.class),
                rs.getString("Name"),
                rs.getString("Slug"),
                rs.getString("grp_name"),
                rs.getString("grp_slug"),
                rs.getString("cat_name"),
                rs.getString("cat_slug"),
                rs.getString("image_url"),
                rs.getString("brand_name")
        ), pageParams.toArray());

        return new CatalogDiscoveryPage(items, total, currentPage, 24, vehicleType);
    }

    @GetMapping("/groups")
    public List<CatalogGroupOption> groups() {
        return cache.getOrLoad(
                CatalogTaxonomyCache.DISCOVERY_GROUPS_KEY,
                new TypeReference<>() {},
                () -> readRouter.read(() -> jdbcTemplate.query("""
                        SELECT COALESCE(pc."Name", c."Name") AS name,
                               COALESCE(pc."Slug", c."Slug") AS slug,
                               COUNT(*) AS cnt
                        FROM "Products" p
                        INNER JOIN "Categories" c ON c."Id" = p."CategoryId"
                        LEFT JOIN "Categories" pc ON pc."Id" = c."ParentId"
                        WHERE """ + CatalogQueryHelper.DISCOVERY_BASE_WHERE + """
                        GROUP BY COALESCE(pc."Name", c."Name"), COALESCE(pc."Slug", c."Slug")
                        ORDER BY name ASC
                        """, (rs, rowNum) -> new CatalogGroupOption(
                        rs.getString("name"), rs.getString("slug"), rs.getInt("cnt")
                ))),
                DISCOVERY_TTL
        );
    }

    @GetMapping("/categories")
    public List<CatalogCategoryOption> categories() {
        return cache.getOrLoad(
                CatalogTaxonomyCache.DISCOVERY_CATEGORIES_KEY,
                new TypeReference<>() {},
                () -> readRouter.read(() -> jdbcTemplate.query("""
                        SELECT c."Name" AS name, c."Slug" AS slug, pc."Slug" AS group_slug, COUNT(*) AS cnt
                        FROM "Products" p
                        INNER JOIN "Categories" c ON c."Id" = p."CategoryId"
                        INNER JOIN "Categories" pc ON pc."Id" = c."ParentId"
                        WHERE """ + CatalogQueryHelper.DISCOVERY_BASE_WHERE + """
                        GROUP BY c."Name", c."Slug", pc."Slug"
                        ORDER BY c."Name" ASC
                        """, (rs, rowNum) -> new CatalogCategoryOption(
                        rs.getString("name"), rs.getString("slug"), rs.getString("group_slug"), rs.getInt("cnt")
                ))),
                DISCOVERY_TTL
        );
    }

    @GetMapping("/brands")
    public List<CatalogGroupOption> brands() {
        return cache.getOrLoad(
                CatalogTaxonomyCache.DISCOVERY_BRANDS_KEY,
                new TypeReference<>() {},
                () -> readRouter.read(() -> jdbcTemplate.query("""
                        SELECT b."Name" AS name, b."Slug" AS slug, COUNT(*) AS cnt
                        FROM "Products" p
                        INNER JOIN "Brands" b ON b."Id" = p."BrandId"
                        WHERE """ + CatalogQueryHelper.DISCOVERY_BASE_WHERE + """
                          AND b."Slug" <> 'marca-a-confirmar'
                        GROUP BY b."Name", b."Slug"
                        ORDER BY b."Name" ASC
                        """, (rs, rowNum) -> new CatalogGroupOption(
                        rs.getString("name"), rs.getString("slug"), rs.getInt("cnt")
                ))),
                DISCOVERY_TTL
        );
    }

    @GetMapping("/makes")
    public List<CatalogGroupOption> makes() {
        return cache.getOrLoad(
                CatalogTaxonomyCache.DISCOVERY_MAKES_KEY,
                new TypeReference<>() {},
                () -> readRouter.read(() -> jdbcTemplate.query("""
                        SELECT p."VehicleMake" AS name, p."VehicleMakeSlug" AS slug, COUNT(*) AS cnt
                        FROM "Products" p
                        WHERE """ + CatalogQueryHelper.DISCOVERY_BASE_WHERE + """
                          AND p."VehicleMake" IS NOT NULL AND p."VehicleMakeSlug" IS NOT NULL
                        GROUP BY p."VehicleMake", p."VehicleMakeSlug"
                        ORDER BY p."VehicleMake" ASC
                        """, (rs, rowNum) -> new CatalogGroupOption(
                        rs.getString("name"), rs.getString("slug"), rs.getInt("cnt")
                ))),
                DISCOVERY_TTL
        );
    }

    @GetMapping("/{slug}")
    public ResponseEntity<CatalogDiscoveryDetail> detail(@PathVariable String slug) {
        List<CatalogDiscoveryDetail> list = jdbcTemplate.query("""
                SELECT p."Id", p."Name", p."Slug",
                       COALESCE(pc."Name", c."Name") AS grp_name,
                       COALESCE(pc."Slug", c."Slug") AS grp_slug,
                       c."Name" AS cat_name,
                       c."Slug" AS cat_slug,
                       (SELECT pi."Url" FROM "ProductImages" pi WHERE pi."ProductId" = p."Id" ORDER BY pi."SortOrder" ASC LIMIT 1) AS image_url,
                       p."Sku", p."ManufacturerCode", b."Name" AS brand_name,
                       p."VehicleMake", p."VehicleMakeSlug", p."ShortDescription", p."Description"
                FROM "Products" p
                INNER JOIN "Categories" c ON c."Id" = p."CategoryId"
                LEFT JOIN "Categories" pc ON pc."Id" = c."ParentId"
                INNER JOIN "Brands" b ON b."Id" = p."BrandId"
                WHERE """ + CatalogQueryHelper.DISCOVERY_BASE_WHERE + """
                  AND p."Slug" = ?
                LIMIT 1
                """, (rs, rowNum) -> new CatalogDiscoveryDetail(
                rs.getObject("Id", UUID.class),
                rs.getString("Name"),
                rs.getString("Slug"),
                rs.getString("grp_name"),
                rs.getString("grp_slug"),
                rs.getString("cat_name"),
                rs.getString("cat_slug"),
                rs.getString("image_url"),
                rs.getString("Sku"),
                rs.getString("ManufacturerCode"),
                rs.getString("brand_name"),
                rs.getString("VehicleMake"),
                rs.getString("VehicleMakeSlug"),
                rs.getString("ShortDescription"),
                rs.getString("Description")
        ), slug);
        return list.isEmpty() ? ResponseEntity.notFound().build() : ResponseEntity.ok(list.get(0));
    }
}
