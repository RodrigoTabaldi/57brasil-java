package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brasil57.api.security.UserSessionService;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Order;
import com.brasil57.domain.OrderStatus;
import com.brasil57.domain.Product;
import com.brasil57.domain.StoreRole;
import com.brasil57.domain.StoreUser;
import com.brasil57.domain.StoreUserRole;
import com.brasil57.infrastructure.repository.AuditLogRepository;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.OrderRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.StoreRoleRepository;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.brasil57.infrastructure.repository.StoreUserRoleRepository;
import com.brasil57.infrastructure.security.TotpService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "brasil57.environment=Testing",
        "brasil57.admin.owner-email=owner-admin@example.test"
})
class AdminProductPublishingIntegrationTest extends PostgresIntegrationTestBase {
    private static final String ADMIN_EMAIL = "owner-admin@example.test";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired CategoryRepository categoryRepository;
    @Autowired BrandRepository brandRepository;
    @Autowired ProductRepository productRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired StoreUserRepository userRepository;
    @Autowired StoreRoleRepository roleRepository;
    @Autowired StoreUserRoleRepository userRoleRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired UserSessionService sessionService;

    @Test
    void fullAdminMfaPublishingAuditAndSupplierWorkflow() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category category = new Category(); category.setName("Teste"); category.setSlug("category-" + suffix);
        categoryRepository.saveAndFlush(category);

        Brand placeholder = brandRepository.findBySlug("marca-a-confirmar").orElseGet(() -> {
            Brand b = new Brand(); b.setName("A confirmar"); b.setSlug("marca-a-confirmar");
            return brandRepository.saveAndFlush(b);
        });
        Brand realBrand = new Brand(); realBrand.setName("Marca real"); realBrand.setSlug("brand-" + suffix);
        brandRepository.saveAndFlush(realBrand);

        StoreRole adminRole = roleRepository.findByNormalizedName("ADMINISTRATOR").orElseGet(() -> {
            StoreRole r = new StoreRole(); r.setName("Administrator"); r.setNormalizedName("ADMINISTRATOR");
            return roleRepository.saveAndFlush(r);
        });

        String otherAdminEmail = "other-" + suffix + "@example.test";
        StoreUser otherAdmin = createUser(otherAdminEmail, "Outro");
        userRoleRepository.saveAndFlush(new StoreUserRole(otherAdmin.getId(), adminRole.getId()));

        StoreUser admin = userRepository.findByNormalizedEmail(ADMIN_EMAIL.toUpperCase(Locale.ROOT)).orElseGet(() -> {
            StoreUser u = createUser(ADMIN_EMAIL, "Admin Teste");
            userRoleRepository.saveAndFlush(new StoreUserRole(u.getId(), adminRole.getId()));
            return u;
        });
        admin.setTwoFactorEnabled(false);
        admin.setAccessFailedCount(0);
        admin.setLockoutEnd(null);
        userRepository.saveAndFlush(admin);
        String customerEmail = "cust-" + suffix + "@example.test";
        createUser(customerEmail, "Cliente Teste");

        // Non-owner admin cannot login to admin session or access admin identity
        mockMvc.perform(post("/api/v1/admin/session").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", otherAdminEmail, "password", "StrongPassword1!"))))
                .andExpect(status().isUnauthorized());

        MvcResult otherLogin = mockMvc.perform(post("/api/v1/account/login").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", otherAdminEmail, "password", "StrongPassword1!"))))
                .andExpect(status().isOk()).andReturn();
        mockMvc.perform(get("/api/v1/admin/identity").cookie(otherLogin.getResponse().getCookie("BRASIL57_SESSION")))
                .andExpect(status().isForbidden());

        // Anonymous admin access -> 401
        mockMvc.perform(get("/api/v1/admin/orders")).andExpect(status().isUnauthorized());

        // First login triggers MFA setup
        MvcResult setupInit = mockMvc.perform(post("/api/v1/admin/session").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", ADMIN_EMAIL, "password", "StrongPassword1!"))))
                .andExpect(status().isOk()).andReturn();
        Cookie setupCookie = setupInit.getResponse().getCookie("BRASIL57_SESSION");
        assertNotNull(setupCookie);
        mockMvc.perform(get("/api/v1/admin/orders").cookie(setupCookie)).andExpect(status().isForbidden());

        // Complete MFA setup with valid TOTP code
        String key = sessionService.getAuthenticatorKey(admin.getId());
        String totpCode = TotpService.computeCode(key, Instant.now().getEpochSecond() / 30L);
        MvcResult mfaDone = mockMvc.perform(post("/api/v1/admin/mfa/setup").cookie(setupCookie)
                        .header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("code", totpCode))))
                .andExpect(status().isOk()).andReturn();
        Cookie adminCookie = mfaDone.getResponse().getCookie("BRASIL57_SESSION");
        if (adminCookie == null) adminCookie = setupCookie;

        mockMvc.perform(get("/api/v1/admin/orders").cookie(adminCookie)).andExpect(status().isOk());

        // Logout and relogin with TOTP
        mockMvc.perform(delete("/api/v1/admin/session").cookie(adminCookie).header("Origin", "http://localhost"))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/admin/orders").cookie(adminCookie)).andExpect(status().isUnauthorized());

        MvcResult relogin = mockMvc.perform(post("/api/v1/admin/session").header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", ADMIN_EMAIL, "password", "StrongPassword1!", "code", totpCode))))
                .andExpect(status().isNoContent()).andReturn();
        adminCookie = relogin.getResponse().getCookie("BRASIL57_SESSION");
        assertNotNull(adminCookie);

        // Visits & overview
        mockMvc.perform(post("/api/v1/visits").header("Origin", "http://localhost")).andExpect(status().isNoContent());
        JsonNode overview = objectMapper.readTree(mockMvc.perform(get("/api/v1/admin/overview").cookie(adminCookie))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(overview.get("visitsToday").asLong() >= 1);

        // Supplier confirmation transitions
        Order order = new Order();
        order.setCartId(UUID.randomUUID());
        order.setIdempotencyKey(UUID.randomUUID().toString().replace("-", ""));
        order.setRequestHash("A".repeat(64));
        order.setBuyerEmail("hist-" + suffix + "@example.test");
        order.setBuyerName("Nome histórico");
        order.setStatus(OrderStatus.Cancelled);
        order.setItemsTotal(new BigDecimal("20"));
        orderRepository.saveAndFlush(order);

        String supplierPath = "/api/v1/admin/orders/" + order.getId() + "/supplier-confirmation";
        mockMvc.perform(post(supplierPath).cookie(adminCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "Confirmed", "details", "Fornecedor, protocolo 123"))))
                .andExpect(status().isConflict());
        mockMvc.perform(post(supplierPath).cookie(adminCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "Pending", "details", " "))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(supplierPath).cookie(adminCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "Pending", "details", "Contato iniciado"))))
                .andExpect(status().isNoContent());
        mockMvc.perform(post(supplierPath).cookie(adminCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "Unavailable", "details", "SKU-1 indisponível"))))
                .andExpect(status().isNoContent());
        mockMvc.perform(post(supplierPath).cookie(adminCookie).header("Origin", "http://localhost")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "Confirmed", "details", "Sem nova consulta"))))
                .andExpect(status().isConflict());

        // Create draft, edit, add/reorder/delete images, publish, unpublish
        String draftSku = "DRAFT-" + suffix;
        Map<String, Object> draftInput = new LinkedHashMap<>();
        draftInput.put("name", "Produto de teste"); draftInput.put("slug", draftSku.toLowerCase(Locale.ROOT));
        draftInput.put("sku", draftSku); draftInput.put("categoryId", category.getId()); draftInput.put("brandId", realBrand.getId());
        draftInput.put("price", 10); draftInput.put("stock", 0); draftInput.put("published", false);
        draftInput.put("priceSourceReference", "Tabela verificada 123");
        draftInput.put("weightKg", 1); draftInput.put("heightCm", 1); draftInput.put("widthCm", 1); draftInput.put("lengthCm", 1);

        MvcResult createdDraft = mockMvc.perform(post("/api/v1/admin/products").cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON).content(json(draftInput)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode draftBody = objectMapper.readTree(createdDraft.getResponse().getContentAsString());
        UUID draftId = UUID.fromString(draftBody.get("id").asText());
        UUID priceId = UUID.fromString(draftBody.get("priceId").asText());
        assertNotEquals(new UUID(0, 0), priceId);

        // Invalid decimal rejected
        mockMvc.perform(patch("/api/v1/admin/products/" + draftId).cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("price", new BigDecimal("10.999"), "priceSourceReference", "Tabela verificada 123"))))
                .andExpect(status().isBadRequest());

        // Images add + reorder + publish
        String firstImgId = objectMapper.readTree(mockMvc.perform(post("/api/v1/admin/products/" + draftId + "/images")
                        .cookie(adminCookie).header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("url", "https://example.test/first.jpg", "altText", "Primeira", "sortOrder", 0))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
        String secondImgId = objectMapper.readTree(mockMvc.perform(post("/api/v1/admin/products/" + draftId + "/images")
                        .cookie(adminCookie).header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("url", "https://example.test/second.jpg", "altText", "Segunda", "sortOrder", 1))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(put("/api/v1/admin/products/" + draftId + "/images/order").cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("imageIds", List.of(secondImgId, firstImgId)))))
                .andExpect(status().isNoContent());

        mockMvc.perform(patch("/api/v1/admin/products/" + draftId).cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("published", true))))
                .andExpect(status().isNoContent());

        String pubBody = mockMvc.perform(get("/api/v1/products/" + draftSku.toLowerCase(Locale.ROOT)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(pubBody.indexOf("second.jpg") < pubBody.indexOf("first.jpg"));

        // Placeholder brand cannot publish; case-insensitive SKU conflict enforced by IX_Products_NormalizedSku
        String pubSku = "PUBLISH-" + suffix;
        Map<String, Object> pubInput = new LinkedHashMap<>(draftInput);
        pubInput.put("name", "Peça verificada"); pubInput.put("slug", pubSku.toLowerCase(Locale.ROOT));
        pubInput.put("sku", pubSku); pubInput.put("published", true); pubInput.put("brandId", placeholder.getId());
        mockMvc.perform(post("/api/v1/admin/products").cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON).content(json(pubInput)))
                .andExpect(status().isBadRequest());

        pubInput.put("brandId", realBrand.getId());
        mockMvc.perform(post("/api/v1/admin/products").cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON).content(json(pubInput)))
                .andExpect(status().isCreated());

        // Case-insensitive duplicate SKU -> 409 Conflict!
        Map<String, Object> dupSku = new LinkedHashMap<>(draftInput);
        dupSku.put("name", "Duplicado"); dupSku.put("slug", "other-" + suffix); dupSku.put("sku", pubSku.toLowerCase(Locale.ROOT));
        mockMvc.perform(post("/api/v1/admin/products").cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON).content(json(dupSku)))
                .andExpect(status().isConflict());

        // Price change without source ref -> 400; with source ref -> 204 + audit log
        Product savedPub = productRepository.findBySkuIgnoreCase(pubSku).orElseThrow();
        mockMvc.perform(patch("/api/v1/admin/products/" + savedPub.getId()).cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("price", 12))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/v1/admin/products/" + savedPub.getId()).cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("price", 12, "priceSourceReference", "Tabela de preços 5"))))
                .andExpect(status().isNoContent());
        assertTrue(auditLogRepository.existsByEntityIdAndAction(savedPub.getId(), "update_price"));

        // Inventory adjustment + audit
        mockMvc.perform(post("/api/v1/admin/inventory/" + savedPub.getId() + "/adjustments").cookie(adminCookie)
                        .header("Origin", "http://localhost").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("delta", 1, "sourceReference", "Nota fiscal 124", "reason", "Recebimento de mercadoria"))))
                .andExpect(status().isNoContent());
        var stockAudits = auditLogRepository.findByEntityIdAndActionStartingWithOrderByCreatedAtDesc(savedPub.getId(), "stock_adjust_");
        assertFalse(stockAudits.isEmpty());
        assertTrue(stockAudits.get(0).getEvidenceSnapshot().contains("Nota fiscal 124"));
    }

    private StoreUser createUser(String email, String fullName) {
        StoreUser u = new StoreUser();
        u.setUserName(email); u.setNormalizedUserName(email.toUpperCase(Locale.ROOT));
        u.setEmail(email); u.setNormalizedEmail(email.toUpperCase(Locale.ROOT));
        u.setFullName(fullName); u.setPasswordHash(passwordEncoder.encode("StrongPassword1!"));
        return userRepository.saveAndFlush(u);
    }

    private String json(Object o) throws Exception {
        return objectMapper.writeValueAsString(o);
    }
}
