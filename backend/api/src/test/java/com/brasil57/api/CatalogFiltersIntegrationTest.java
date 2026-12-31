package com.brasil57.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.brasil57.api.seed.CatalogSeed;
import com.brasil57.domain.Brand;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Product;
import com.brasil57.domain.ProductApplication;
import com.brasil57.domain.ProductImage;
import com.brasil57.domain.VehicleMake;
import com.brasil57.domain.VehicleModel;
import com.brasil57.domain.VehicleVersion;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.ProductApplicationRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.brasil57.infrastructure.repository.VehicleMakeRepository;
import com.brasil57.infrastructure.repository.VehicleModelRepository;
import com.brasil57.infrastructure.repository.VehicleVersionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "brasil57.environment=Development",
        "brasil57.db.catalog-replica=Host=127.0.0.1;Port=1;Database=test;Username=test;Password=test;Timeout=1"
})
class CatalogFiltersIntegrationTest extends PostgresIntegrationTestBase {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired CategoryRepository categoryRepository;
    @Autowired BrandRepository brandRepository;
    @Autowired ProductRepository productRepository;
    @Autowired VehicleMakeRepository vehicleMakeRepository;
    @Autowired VehicleModelRepository vehicleModelRepository;
    @Autowired VehicleVersionRepository vehicleVersionRepository;
    @Autowired ProductApplicationRepository productApplicationRepository;
    @Autowired CatalogSeed catalogSeed;
    @Autowired JdbcTemplate jdbcTemplate;

    @Test
    void catalogFallsBackToPrimaryWhenReplicaIsUnreachable() throws Exception {
        mockMvc.perform(get("/api/v1/catalog-items").param("group", "missing"))
                .andExpect(status().isOk());
    }

    @Test
    void discoveryGroupsCacheExpiresAndReflectsDatabaseChanges() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category cat = saveCategory("Antes " + suffix, "group-" + suffix, null);
        Brand brand = saveBrand("Teste", "brand-" + suffix);
        Product p = new Product();
        p.setName("Teste"); p.setSlug("product-" + suffix); p.setSku("57BR-" + suffix);
        p.setCategoryId(cat.getId()); p.setBrandId(brand.getId());
        p.setCatalogVisible(true); p.setInventory(new InventoryItem());
        productRepository.saveAndFlush(p);

        String before = mockMvc.perform(get("/api/v1/catalog-items/groups"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(before.contains("Antes " + suffix));

        cat.setName("Depois " + suffix);
        categoryRepository.saveAndFlush(cat);

        String cached = mockMvc.perform(get("/api/v1/catalog-items/groups"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(cached.contains("Antes " + suffix));

        Thread.sleep(5500);
        String refreshed = mockMvc.perform(get("/api/v1/catalog-items/groups"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(refreshed.contains("Depois " + suffix));
        assertFalse(refreshed.contains("Antes " + suffix));
    }

    @Test
    void publishedProductsAreFilteredAndPaginatedWithoutDraftsOrInactiveProducts() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category cat = saveCategory("Categoria teste", "category-" + suffix, null);
        Brand brand = saveBrand("Marca teste", "brand-" + suffix);
        List<Product> products = new ArrayList<>();
        for (int i = 0; i < 27; i++) {
            Product p = new Product();
            p.setName(String.format("Produto %s %02d", suffix, i));
            p.setSlug("product-" + suffix + "-" + i);
            p.setSku("SKU-" + suffix + "-" + i);
            p.setCategoryId(cat.getId()); p.setBrandId(brand.getId());
            p.setPrice(new BigDecimal("10"));
            p.setPriceSourceReference("Tabela verificada");
            p.setPublished(i != 24);
            p.setInactive(i == 25);
            p.setInventory(new InventoryItem());
            products.add(p);
        }
        productRepository.saveAllAndFlush(products);

        String filter = "q=" + suffix + "&category=" + cat.getSlug() + "&brand=" + brand.getSlug();
        JsonNode first = getJson("/api/v1/products?" + filter + "&page=1");
        JsonNode second = getJson("/api/v1/products?" + filter + "&page=2");
        assertEquals(25, first.get("total").asInt());
        assertEquals(24, first.get("items").size());
        assertEquals(products.get(26).getId().toString(), second.get("items").get(0).get("id").asText());

        JsonNode beyond = getJson("/api/v1/products?" + filter + "&page=3");
        assertEquals(25, beyond.get("total").asInt());
        assertEquals(0, beyond.get("items").size());

        JsonNode facets = getJson("/api/v1/products/facets?" + filter);
        assertEquals(25, facets.get("brands").get(0).get("count").asInt());

        mockMvc.perform(get("/api/v1/products/" + products.get(25).getSlug())).andExpect(status().isNotFound());
    }

    @Test
    void seedClassifiesProductsAndCatalogFiltersParentAndSubcategory() throws Exception {
        catalogSeed.ensureDepartments();
        catalogSeed.ensureProducts();
        catalogSeed.ensureProducts();

        Product prod = productRepository.findBySkuIgnoreCase("57BR-011064").orElseThrow();
        Category sub = categoryRepository.findById(prod.getCategoryId()).orElseThrow();
        Category parentCat = categoryRepository.findById(sub.getParentId()).orElseThrow();
        Brand brand = brandRepository.findById(prod.getBrandId()).orElseThrow();

        assertEquals("iluminacao-lanterna-traseira", sub.getSlug());
        assertEquals("iluminacao", parentCat.getSlug());
        assertEquals("chevrolet", prod.getVehicleMakeSlug());
        assertEquals("importado", brand.getSlug());

        JsonNode parentRes = getJson("/api/v1/catalog-items?group=iluminacao");
        JsonNode childRes = getJson("/api/v1/catalog-items?group=iluminacao-lanterna-traseira");
        JsonNode byMake = getJson("/api/v1/catalog-items?make=volkswagen");
        JsonNode byBrand = getJson("/api/v1/catalog-items?brand=arteb");

        assertTrue(parentRes.get("total").asInt() >= 621);
        assertEquals(621, childRes.get("total").asInt());
        assertEquals(437, byMake.get("total").asInt());
        assertEquals(205, byBrand.get("total").asInt());
    }

    @Test
    void catalogVehicleFilterRequiresRecordedSourceAndCombinesCategory() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category cat = saveCategory("Freios teste", "freios-" + suffix, null);
        Brand brand = saveBrand("Marca teste", "marca-" + suffix);

        Product verified = new Product();
        verified.setName("Freio confirmado"); verified.setSlug("confirmado-" + suffix); verified.setSku("57BR-" + suffix);
        verified.setCategoryId(cat.getId()); verified.setBrandId(brand.getId());
        verified.setCatalogVisible(true);
        verified.setVehicleFamilies(new String[]{"moto", "carro"});
        verified.setCompatibilitySourceReference("Catálogo fabricante");
        verified.setInventory(new InventoryItem());

        Product unverified = new Product();
        unverified.setName("Freio pendente"); unverified.setSlug("pendente-" + suffix); unverified.setSku("57BR-P-" + suffix);
        unverified.setCategoryId(cat.getId()); unverified.setBrandId(brand.getId());
        unverified.setCatalogVisible(true);
        unverified.setVehicleFamilies(new String[]{"moto"});
        unverified.setInventory(new InventoryItem());

        productRepository.saveAllAndFlush(List.of(verified, unverified));

        JsonNode result = getJson("/api/v1/catalog-items?group=" + cat.getSlug() + "&vehicleType=moto");
        assertEquals(1, result.get("items").size());
        assertEquals(verified.getId().toString(), result.get("items").get(0).get("id").asText());

        assertEquals(0, getJson("/api/v1/catalog-items?group=" + cat.getSlug() + "&brand=outra-marca").get("total").asInt());
        assertEquals(0, getJson("/api/v1/catalog-items?group=" + cat.getSlug() + "&q=%25").get("total").asInt());
        assertEquals(0, getJson("/api/v1/catalog-items?group=" + cat.getSlug() + "&q=_").get("total").asInt());
        assertEquals(0, getJson("/api/v1/catalog-items?group=" + cat.getSlug() + "&vehicleType=caminhao").get("total").asInt());
        mockMvc.perform(get("/api/v1/catalog-items").param("vehicleType", "onibus")).andExpect(status().isBadRequest());
    }

    @Test
    void parentCategoryDescriptionAndSortAreAppliedInDatabase() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category parent = saveCategory("Freios", "freios-p-" + suffix, null);
        Category child = saveCategory("Pastilhas", "pastilhas-" + suffix, parent.getId());
        Brand brand = saveBrand("Marca teste", "marca-p-" + suffix);

        Product p1 = new Product();
        p1.setName("Primeiro"); p1.setSlug("primeiro-" + suffix); p1.setSku("A-" + suffix);
        p1.setCategoryId(child.getId()); p1.setBrandId(brand.getId());
        p1.setPrice(new BigDecimal("20")); p1.setPublished(true);
        p1.setPriceSourceReference("Tabela de preços"); p1.setDescription("termo exclusivo");
        InventoryItem i1 = new InventoryItem(); i1.setOnHand(1); p1.setInventory(i1);

        Product p2 = new Product();
        p2.setName("Segundo"); p2.setSlug("segundo-" + suffix); p2.setSku("B-" + suffix);
        p2.setCategoryId(child.getId()); p2.setBrandId(brand.getId());
        p2.setPrice(new BigDecimal("10")); p2.setPublished(true);
        p2.setPriceSourceReference("Tabela de preços"); p2.setDescription("termo exclusivo");
        InventoryItem i2 = new InventoryItem(); i2.setOnHand(1); p2.setInventory(i2);

        productRepository.saveAllAndFlush(List.of(p1, p2));

        JsonNode result = getJson("/api/v1/products?category=" + parent.getSlug() + "&q=exclusivo&sort=price_asc");
        assertEquals(2, result.get("total").asInt());
        assertEquals(p2.getId().toString(), result.get("items").get(0).get("id").asText());
        assertEquals(p1.getId().toString(), result.get("items").get(1).get("id").asText());
        assertEquals(0, getJson("/api/v1/products?category=" + parent.getSlug() + "&q=%25").get("total").asInt());
        mockMvc.perform(get("/api/v1/products").param("sort", "unknown")).andExpect(status().isBadRequest());
    }

    @Test
    void vehicleApplicationIsHiddenUntilItsDocumentIsRecorded() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        VehicleMake make = new VehicleMake(); make.setName("Marca teste " + suffix);
        vehicleMakeRepository.saveAndFlush(make);
        VehicleModel model = new VehicleModel(); model.setName("Modelo teste"); model.setMakeId(make.getId());
        vehicleModelRepository.saveAndFlush(model);
        VehicleVersion version = new VehicleVersion();
        version.setName("Versão teste"); version.setModelId(model.getId()); version.setStartYear(2020); version.setEndYear(2022);
        vehicleVersionRepository.saveAndFlush(version);

        Category cat = saveCategory("Teste", "cat-app-" + suffix, null);
        Brand brand = saveBrand("Teste", "brand-app-" + suffix);
        Product product = new Product();
        product.setName("Peça teste"); product.setSlug("application-" + suffix); product.setSku("APP-" + suffix);
        product.setCategoryId(cat.getId()); product.setBrandId(brand.getId());
        product.setPrice(new BigDecimal("10")); product.setPublished(true);
        product.setPriceSourceReference("Tabela preço 4"); product.setStockSourceReference("Nota fiscal 123");
        InventoryItem inv = new InventoryItem(); inv.setOnHand(1); product.setInventory(inv);
        productRepository.saveAndFlush(product);

        ProductApplication app = new ProductApplication();
        app.setProductId(product.getId()); app.setVehicleVersionId(version.getId());
        app.setStartYear(2020); app.setEndYear(2022);
        productApplicationRepository.saveAndFlush(app);

        assertEquals(0, getJson("/api/v1/products/" + product.getSlug() + "/applications").size());
        assertEquals(0, getJson("/api/v1/products?vehicleVersion=" + version.getId() + "&category=" + cat.getSlug()).get("total").asInt());

        jdbcTemplate.update("UPDATE \"Products\" SET \"CompatibilitySourceReference\" = ? WHERE \"Id\" = ?",
                "Catálogo fabricante 5", product.getId());

        assertEquals(1, getJson("/api/v1/products/" + product.getSlug() + "/applications").size());
        assertEquals(1, getJson("/api/v1/products?vehicleVersion=" + version.getId() + "&category=" + cat.getSlug()).get("total").asInt());
    }

    @Test
    void priceAndFacetsIgnoreOwnStockAndRejectInvalidPriceRange() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category cat = saveCategory("Teste", "teste-" + suffix, null);
        Brand brand = saveBrand("Teste", "teste-b-" + suffix);

        Product avail = new Product();
        avail.setName("Peça disponível"); avail.setSlug("avail-" + suffix); avail.setSku("AVAIL-" + suffix);
        avail.setCategoryId(cat.getId()); avail.setBrandId(brand.getId());
        avail.setPrice(new BigDecimal("10")); avail.setPriceSourceReference("Tabela de preços"); avail.setPublished(true);
        InventoryItem inv1 = new InventoryItem(); inv1.setOnHand(1); avail.setInventory(inv1);

        Product noStock = new Product();
        noStock.setName("Peça sem estoque próprio"); noStock.setSlug("nostock-" + suffix); noStock.setSku("NOSTOCK-" + suffix);
        noStock.setCategoryId(cat.getId()); noStock.setBrandId(brand.getId());
        noStock.setPrice(new BigDecimal("20")); noStock.setPriceSourceReference("Tabela de preços"); noStock.setPublished(true);
        noStock.setInventory(new InventoryItem());

        Product draft = new Product();
        draft.setName("Peça em cadastro"); draft.setSlug("draft-" + suffix); draft.setSku("DRAFT-" + suffix);
        draft.setCategoryId(cat.getId()); draft.setBrandId(brand.getId());
        draft.setPrice(new BigDecimal("25")); draft.setCatalogVisible(true);
        draft.setInventory(new InventoryItem());

        productRepository.saveAllAndFlush(List.of(avail, noStock, draft));

        String query = "category=" + cat.getSlug() + "&minPrice=0&maxPrice=15";
        JsonNode products = getJson("/api/v1/products?" + query);
        assertEquals(1, products.get("total").asInt());
        assertEquals(avail.getId().toString(), products.get("items").get(0).get("id").asText());

        JsonNode facets = getJson("/api/v1/products/facets?" + query);
        assertEquals(cat.getSlug(), facets.get("categories").get(0).get("slug").asText());
        assertEquals(1, facets.get("brands").get(0).get("count").asInt());

        assertEquals(2, getJson("/api/v1/products?category=" + cat.getSlug()).get("total").asInt());
        mockMvc.perform(get("/api/v1/products").param("minPrice", "20").param("maxPrice", "10"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void vehicleFamilyFilterUsesGinIndexableContainmentAndExcludesUnpublishedDrafts() throws Exception {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        Category cat = saveCategory("Categoria de teste", "family-test-" + suffix, null);
        Brand brand = saveBrand("Marca de teste", "family-brand-" + suffix);
        for (String family : List.of("carro", "moto", "caminhao")) {
            Product p = new Product();
            p.setName("Cadastro " + family); p.setSlug("family-" + family + "-" + suffix); p.setSku("FAMILY-" + family + "-" + suffix);
            p.setCategoryId(cat.getId()); p.setBrandId(brand.getId());
            p.setPublished(false); p.setCatalogVisible(true); p.setVehicleFamilies(new String[]{family});
            p.setInventory(new InventoryItem());
            ProductImage img = new ProductImage(); img.setProduct(p); img.setUrl("/demo-products/" + family + ".png"); img.setAltText("Ref");
            p.getImages().add(img);
            productRepository.saveAndFlush(p);
        }
        for (String family : List.of("carro", "moto", "caminhao", "onibus")) {
            JsonNode res = getJson("/api/v1/products?vehicleType=" + family + "&category=" + cat.getSlug());
            assertEquals(0, res.get("total").asInt());
        }
    }

    private Category saveCategory(String name, String slug, UUID parentId) {
        Category c = new Category();
        c.setName(name); c.setSlug(slug); c.setParentId(parentId);
        return categoryRepository.saveAndFlush(c);
    }

    private Brand saveBrand(String name, String slug) {
        Brand b = new Brand();
        b.setName(name); b.setSlug(slug);
        return brandRepository.saveAndFlush(b);
    }

    private JsonNode getJson(String url) throws Exception {
        String body = mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }
}
