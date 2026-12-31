package com.brasil57.api.seed;

import com.brasil57.domain.Brand;
import com.brasil57.domain.Category;
import com.brasil57.domain.InventoryItem;
import com.brasil57.domain.Product;
import com.brasil57.domain.ProductImage;
import com.brasil57.infrastructure.repository.BrandRepository;
import com.brasil57.infrastructure.repository.CategoryRepository;
import com.brasil57.infrastructure.repository.ProductImageRepository;
import com.brasil57.infrastructure.repository.ProductRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class CatalogSeed {
    private record Dept(String name, String slug) {}

    private static final List<Dept> DEPARTMENTS = List.of(
            new Dept("Carros", "carros"),
            new Dept("Caminhonetes e SUVs", "caminhonetes-e-suvs"),
            new Dept("Caminhões e veículos pesados", "caminhoes-e-veiculos-pesados"),
            new Dept("Motocicletas", "motocicletas"),
            new Dept("Motor", "motor"),
            new Dept("Suspensão e direção", "suspensao-e-direcao"),
            new Dept("Freios", "freios"),
            new Dept("Pneus e rodas", "pneus-e-rodas"),
            new Dept("Sistema elétrico", "sistema-eletrico"),
            new Dept("Iluminação", "iluminacao"),
            new Dept("Transmissão e câmbio", "transmissao-e-cambio"),
            new Dept("Filtros", "filtros"),
            new Dept("Ignição", "ignicao"),
            new Dept("Arrefecimento", "arrefecimento"),
            new Dept("Escapamento", "escapamento"),
            new Dept("Carroceria", "carroceria"),
            new Dept("Acessórios automotivos", "acessorios-automotivos"),
            new Dept("Áudio e vídeo", "audio-e-video"),
            new Dept("Manutenção e ferramentas", "manutencao-e-ferramentas"),
            new Dept("Lubrificantes e fluidos", "lubrificantes-e-fluidos"),
            new Dept("Kits automotivos", "kits-automotivos")
    );

    public record InitialProduct(
            String sku,
            String category,
            String subcategory,
            String brand,
            String manufacturerCode,
            String name,
            BigDecimal referencePrice,
            String unit,
            String vehicleMake,
            String vehicleModel,
            String imageGroup,
            String rawDescription,
            String imageUrl
    ) {}

    private final CategoryRepository categoryRepository;
    private final BrandRepository brandRepository;
    private final ProductRepository productRepository;
    private final ProductImageRepository productImageRepository;
    private final ObjectMapper objectMapper;

    public CatalogSeed(
            CategoryRepository categoryRepository,
            BrandRepository brandRepository,
            ProductRepository productRepository,
            ProductImageRepository productImageRepository,
            ObjectMapper objectMapper) {
        this.categoryRepository = categoryRepository;
        this.brandRepository = brandRepository;
        this.productRepository = productRepository;
        this.productImageRepository = productImageRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public void ensureDepartments() {
        Set<String> slugs = new HashSet<>();
        for (Category c : categoryRepository.findAll()) {
            slugs.add(c.getSlug().toLowerCase(Locale.ROOT));
        }
        for (Dept d : DEPARTMENTS) {
            if (!slugs.contains(d.slug().toLowerCase(Locale.ROOT))) {
                Category c = new Category();
                c.setName(d.name());
                c.setSlug(d.slug());
                categoryRepository.save(c);
            }
        }
        categoryRepository.flush();
    }

    @Transactional
    public void ensureProducts() {
        List<InitialProduct> products;
        try (InputStream is = new ClassPathResource("catalog-products.json").getInputStream()) {
            products = objectMapper.readValue(is, new TypeReference<>() {});
        } catch (Exception ex) {
            throw new IllegalStateException("Catálogo inicial inválido.", ex);
        }
        if (products == null) {
            throw new IllegalStateException("Catálogo inicial inválido.");
        }

        Set<String> activeSkus = new HashSet<>();
        for (InitialProduct p : products) {
            activeSkus.add(p.sku().toLowerCase(Locale.ROOT));
        }

        Map<String, Product> existing = new HashMap<>();
        for (Product p : productRepository.findAll()) {
            existing.put(p.getSku().toLowerCase(Locale.ROOT), p);
        }
        Map<String, Category> categories = new HashMap<>();
        for (Category c : categoryRepository.findAll()) {
            categories.put(c.getSlug(), c);
        }
        Map<String, Brand> brands = new HashMap<>();
        for (Brand b : brandRepository.findAll()) {
            brands.put(b.getSlug(), b);
        }
        Map<UUID, List<ProductImage>> imagesByProduct = new HashMap<>();
        for (ProductImage img : productImageRepository.findAll()) {
            imagesByProduct.computeIfAbsent(img.getProductId(), k -> new java.util.ArrayList<>()).add(img);
        }

        for (Product stale : existing.values()) {
            if (!stale.isPublished()
                    && stale.getSku().toUpperCase(Locale.ROOT).startsWith("57BR-")
                    && !activeSkus.contains(stale.getSku().toLowerCase(Locale.ROOT))) {
                stale.setInactive(true);
                stale.setCatalogVisible(false);
                productRepository.save(stale);
            }
        }

        int processed = 0;
        for (InitialProduct item : products) {
            String categorySlug = PartTypeSeed.slug(item.category());
            Category category = categories.get(categorySlug);
            if (category == null) {
                category = new Category();
                category.setName(item.category());
                category.setSlug(categorySlug);
                category = categoryRepository.saveAndFlush(category);
                categories.put(categorySlug, category);
            }

            String subcategorySlug = categorySlug + "-" + PartTypeSeed.slug(item.subcategory());
            Category subcategory = categories.get(subcategorySlug);
            if (subcategory == null) {
                subcategory = new Category();
                subcategory.setName(item.subcategory());
                subcategory.setSlug(subcategorySlug);
                subcategory.setParentId(category.getId());
                subcategory = categoryRepository.saveAndFlush(subcategory);
                categories.put(subcategorySlug, subcategory);
            } else if (!Objects.equals(subcategory.getParentId(), category.getId())) {
                throw new IllegalStateException("Subcategoria com hierarquia conflitante: " + subcategorySlug);
            }

            String brandSlug = PartTypeSeed.slug(item.brand());
            Brand brand = brands.get(brandSlug);
            if (brand == null) {
                brand = new Brand();
                brand.setName(item.brand());
                brand.setSlug(brandSlug);
                brand = brandRepository.saveAndFlush(brand);
                brands.put(brandSlug, brand);
            }

            String vehicleMake = (item.vehicleMake() == null || item.vehicleMake().isBlank()) ? null : item.vehicleMake().trim();
            String vehicleMakeSlug = vehicleMake == null ? null : PartTypeSeed.slug(vehicleMake);
            String imageUrl = (item.imageUrl() == null || item.imageUrl().isBlank())
                    ? "/products/lanterna-traseira-padrao.svg"
                    : item.imageUrl().trim();
            String imageAlt = (item.imageUrl() == null || item.imageUrl().isBlank())
                    ? "Imagem ilustrativa de " + item.name()
                    : item.name();

            Product existingProduct = existing.get(item.sku().toLowerCase(Locale.ROOT));
            if (existingProduct != null) {
                if (!existingProduct.isPublished()) {
                    existingProduct.setName(item.name());
                    existingProduct.setManufacturerCode(item.manufacturerCode());
                    existingProduct.setCategoryId(subcategory.getId());
                    existingProduct.setBrandId(brand.getId());
                    existingProduct.setVehicleMake(vehicleMake);
                    existingProduct.setVehicleMakeSlug(vehicleMakeSlug);
                    existingProduct.setInactive(false);
                    existingProduct.setCatalogVisible(true);
                    productRepository.save(existingProduct);

                    List<ProductImage> imgs = imagesByProduct.getOrDefault(existingProduct.getId(), List.of());
                    ProductImage primaryImage = imgs.stream().min(Comparator.comparingInt(ProductImage::getSortOrder)).orElse(null);
                    if (primaryImage == null) {
                        ProductImage newImg = new ProductImage();
                        newImg.setProductId(existingProduct.getId());
                        newImg.setUrl(imageUrl);
                        newImg.setAltText(imageAlt);
                        newImg.setSortOrder(0);
                        productImageRepository.save(newImg);
                    } else {
                        primaryImage.setUrl(imageUrl);
                        primaryImage.setAltText(imageAlt);
                        productImageRepository.save(primaryImage);
                    }
                    if (++processed % 250 == 0) {
                        productRepository.flush();
                    }
                }
                continue;
            }

            String shortDesc = (vehicleMake == null || "Universal".equals(vehicleMake))
                    ? item.subcategory() + " — Fabricante: " + item.brand() + ". Confirme aplicação e disponibilidade antes da compra."
                    : item.subcategory() + " para " + vehicleMake + " — Fabricante: " + item.brand() + ". Confirme aplicação e disponibilidade antes da compra.";
            String description = item.name() + ". Código de referência: " + item.manufacturerCode()
                    + ". Fabricante: " + item.brand() + ". Unidade: " + item.unit()
                    + ". Fonte de cadastro: Carrolândia Dist. de Peças Ltda (07/12/2026). Preço e disponibilidade sob consulta.";

            Product product = new Product();
            product.setName(item.name());
            product.setSlug(item.sku().toLowerCase(Locale.ROOT));
            product.setSku(item.sku());
            product.setManufacturerCode(item.manufacturerCode());
            product.setCategoryId(subcategory.getId());
            product.setBrandId(brand.getId());
            product.setVehicleMake(vehicleMake);
            product.setVehicleMakeSlug(vehicleMakeSlug);
            product.setPrice(item.referencePrice() != null ? item.referencePrice() : BigDecimal.ZERO);
            product.setPublished(false);
            product.setCatalogVisible(true);
            product.setShortDescription(shortDesc);
            product.setDescription(description);

            InventoryItem inv = new InventoryItem();
            inv.setOnHand(0);
            product.setInventory(inv);

            ProductImage img = new ProductImage();
            img.setProduct(product);
            img.setUrl(imageUrl);
            img.setAltText(imageAlt);
            img.setSortOrder(0);
            product.getImages().add(img);

            productRepository.save(product);
            existing.put(product.getSku().toLowerCase(Locale.ROOT), product);
            if (++processed % 250 == 0) {
                productRepository.flush();
            }
        }
        productRepository.flush();
    }
}
