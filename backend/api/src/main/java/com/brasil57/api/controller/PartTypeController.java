package com.brasil57.api.controller;

import com.brasil57.api.security.SameOriginHelper;
import com.brasil57.api.security.UserSessionService;
import com.brasil57.api.seed.PartTypeSeed;
import com.brasil57.domain.PartType;
import com.brasil57.domain.PartTypePurchaseRequest;
import com.brasil57.infrastructure.repository.PartTypePurchaseRequestRepository;
import com.brasil57.infrastructure.repository.PartTypeRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/part-types")
public class PartTypeController {
    public record PartTypeItemDto(UUID id, String name, String slug, String group, String groupSlug, String imageUrl) {}
    public record PartTypePageDto(List<PartTypeItemDto> items, int total, int page, int pageSize) {}
    public record PartTypeGroupDto(String name, String slug, int count) {}
    public record PartTypePurchaseRequestInput(Integer quantity) {}

    private final JdbcTemplate jdbcTemplate;
    private final PartTypeRepository partTypeRepository;
    private final PartTypePurchaseRequestRepository purchaseRequestRepository;
    private final UserSessionService sessionService;

    public PartTypeController(
            JdbcTemplate jdbcTemplate,
            PartTypeRepository partTypeRepository,
            PartTypePurchaseRequestRepository purchaseRequestRepository,
            UserSessionService sessionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.partTypeRepository = partTypeRepository;
        this.purchaseRequestRepository = purchaseRequestRepository;
        this.sessionService = sessionService;
    }

    @GetMapping
    public ResponseEntity<PartTypePageDto> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String group,
            @RequestParam(required = false) Integer page) {
        if ((q != null && q.length() > 120) || (group != null && group.length() > 120)) {
            return ResponseEntity.badRequest().build();
        }
        int currentPage = Math.clamp(page != null ? page : 1, 1, 10000);
        StringBuilder where = new StringBuilder("WHERE 1=1");
        List<Object> params = new ArrayList<>();

        if (q != null && !q.isBlank()) {
            String term = q.trim();
            String pattern = CatalogQueryHelper.containsPattern(term);
            String normalized = PartTypeSeed.slug(term);
            if (!normalized.isEmpty()) {
                String normPattern = "%" + normalized + "%";
                where.append("""
                         AND ("Name" ILIKE ? ESCAPE '\\' OR "Group" ILIKE ? ESCAPE '\\'
                              OR "Slug" LIKE ? OR "GroupSlug" LIKE ?)
                        """);
                params.add(pattern);
                params.add(pattern);
                params.add(normPattern);
                params.add(normPattern);
            } else {
                where.append(" AND (\"Name\" ILIKE ? ESCAPE '\\' OR \"Group\" ILIKE ? ESCAPE '\\')");
                params.add(pattern);
                params.add(pattern);
            }
        }
        if (group != null && !group.isBlank()) {
            where.append(" AND \"GroupSlug\" = ?");
            params.add(group);
        }

        Integer totalObj = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM \"PartTypes\" " + where, Integer.class, params.toArray());
        int total = totalObj != null ? totalObj : 0;

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(24);
        pageParams.add((currentPage - 1) * 24);
        List<PartTypeItemDto> items = jdbcTemplate.query("""
                SELECT "Id", "Name", "Slug", "Group", "GroupSlug", "ImageUrl"
                FROM "PartTypes"
                """ + where + " ORDER BY \"Group\" ASC, \"Name\" ASC LIMIT ? OFFSET ?",
                (rs, rn) -> new PartTypeItemDto(
                        rs.getObject("Id", UUID.class),
                        rs.getString("Name"),
                        rs.getString("Slug"),
                        rs.getString("Group"),
                        rs.getString("GroupSlug"),
                        rs.getString("ImageUrl")
                ),
                pageParams.toArray()
        );
        return ResponseEntity.ok(new PartTypePageDto(items, total, currentPage, 24));
    }

    @GetMapping("/groups")
    public List<PartTypeGroupDto> groups() {
        return jdbcTemplate.query("""
                SELECT "Group" AS name, "GroupSlug" AS slug, COUNT(*) AS cnt
                FROM "PartTypes"
                GROUP BY "Group", "GroupSlug"
                ORDER BY "Group" ASC
                """, (rs, rn) -> new PartTypeGroupDto(rs.getString("name"), rs.getString("slug"), rs.getInt("cnt")));
    }

    @GetMapping("/{slug}")
    public ResponseEntity<PartTypeItemDto> detail(@PathVariable String slug) {
        return partTypeRepository.findBySlug(slug)
                .map(pt -> ResponseEntity.ok(new PartTypeItemDto(
                        pt.getId(), pt.getName(), pt.getSlug(), pt.getGroup(), pt.getGroupSlug(), pt.getImageUrl())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @PostMapping("/{slug}/purchase-requests")
    public ResponseEntity<?> createPurchaseRequest(
            @PathVariable String slug,
            @RequestBody(required = false) PartTypePurchaseRequestInput input,
            HttpServletRequest request) {
        if (!SameOriginHelper.isSameOrigin(request)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        int qty = (input == null || input.quantity() == null) ? 1 : input.quantity();
        if (qty < 1 || qty > 99) {
            return GlobalExceptionHandler.validationProblem(Map.of("quantity", List.of("Informe uma quantidade entre 1 e 99.")));
        }
        UUID userId = sessionService.currentUserId();
        if (userId == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        PartType partType = partTypeRepository.findBySlug(slug).orElse(null);
        if (partType == null) {
            return ResponseEntity.notFound().build();
        }
        PartTypePurchaseRequest req = new PartTypePurchaseRequest();
        req.setUserId(userId);
        req.setPartTypeId(partType.getId());
        req.setQuantity(qty);
        purchaseRequestRepository.saveAndFlush(req);
        return ResponseEntity.accepted().body(Map.of(
                "id", req.getId(),
                "message", "Solicitação registrada. A equipe confirmará preço e disponibilidade antes de concluir a compra."
        ));
    }
}
