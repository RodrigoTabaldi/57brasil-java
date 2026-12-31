package com.brasil57.api.controller;

import com.brasil57.api.cache.CatalogTaxonomyCache;
import com.brasil57.api.security.SameOriginHelper;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.VehicleMakeRepository;
import com.brasil57.infrastructure.repository.VehicleModelRepository;
import com.brasil57.infrastructure.repository.VehicleVersionRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class TaxonomyAndVehicleController {
    public record CategoryOption(UUID id, String name, String slug, UUID parentId) {}
    public record BrandOption(UUID id, String name, String slug) {}
    public record VehicleMakeDto(UUID id, String name) {}
    public record VehicleModelDto(UUID id, String name) {}
    public record VehicleVersionDto(UUID id, String name, int startYear, int endYear) {}

    private final CategoryRepository categoryRepository;
    private final BrandRepository brandRepository;
    private final VehicleMakeRepository makeRepository;
    private final VehicleModelRepository modelRepository;
    private final VehicleVersionRepository versionRepository;
    private final CatalogTaxonomyCache cache;
    private final JdbcTemplate jdbcTemplate;

    public TaxonomyAndVehicleController(
            CategoryRepository categoryRepository,
            BrandRepository brandRepository,
            VehicleMakeRepository makeRepository,
            VehicleModelRepository modelRepository,
            VehicleVersionRepository versionRepository,
            CatalogTaxonomyCache cache,
            JdbcTemplate jdbcTemplate) {
        this.categoryRepository = categoryRepository;
        this.brandRepository = brandRepository;
        this.makeRepository = makeRepository;
        this.modelRepository = modelRepository;
        this.versionRepository = versionRepository;
        this.cache = cache;
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/categories")
    public List<CategoryOption> categories() {
        return cache.getOrLoad(
                CatalogTaxonomyCache.CATEGORIES_KEY,
                new TypeReference<>() {},
                () -> categoryRepository.findByActiveTrueOrderByNameAsc().stream()
                        .map(c -> new CategoryOption(c.getId(), c.getName(), c.getSlug(), c.getParentId()))
                        .toList()
        );
    }

    @GetMapping("/brands")
    public List<BrandOption> brands() {
        return cache.getOrLoad(
                CatalogTaxonomyCache.BRANDS_KEY,
                new TypeReference<>() {},
                () -> brandRepository.findBySlugNotOrderByNameAsc("marca-a-confirmar").stream()
                        .map(b -> new BrandOption(b.getId(), b.getName(), b.getSlug()))
                        .toList()
        );
    }

    @GetMapping("/vehicles/makes")
    public List<VehicleMakeDto> makes() {
        return makeRepository.findAllByOrderByNameAsc().stream()
                .map(m -> new VehicleMakeDto(m.getId(), m.getName()))
                .toList();
    }

    @GetMapping("/vehicles/models")
    public List<VehicleModelDto> models(@RequestParam UUID makeId) {
        return modelRepository.findByMakeIdOrderByNameAsc(makeId).stream()
                .map(m -> new VehicleModelDto(m.getId(), m.getName()))
                .toList();
    }

    @GetMapping("/vehicles/versions")
    public List<VehicleVersionDto> versions(@RequestParam UUID modelId) {
        return versionRepository.findByModelIdOrderByNameAsc(modelId).stream()
                .map(v -> new VehicleVersionDto(v.getId(), v.getName(), v.getStartYear(), v.getEndYear()))
                .toList();
    }

    @PostMapping("/visits")
    public ResponseEntity<Void> recordVisit(HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        jdbcTemplate.update("""
                INSERT INTO "DailyVisits" ("Day", "Count") VALUES (?, 1)
                ON CONFLICT ("Day") DO UPDATE SET "Count" = "DailyVisits"."Count" + 1
                """, day);
        return ResponseEntity.noContent().build();
    }
}
