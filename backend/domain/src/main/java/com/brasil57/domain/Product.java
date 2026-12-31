package com.brasil57.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "Products")
public class Product {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "Name", nullable = false, length = 240)
    private String name;

    @Column(name = "Slug", nullable = false, length = 180, unique = true)
    private String slug;

    @Column(name = "Sku", nullable = false, length = 80, unique = true)
    private String sku;

    @Column(name = "ManufacturerCode", length = 100)
    private String manufacturerCode;

    @Column(name = "ShortDescription", columnDefinition = "text")
    private String shortDescription;

    @Column(name = "Description", columnDefinition = "text")
    private String description;

    @Column(name = "CategoryId", nullable = false)
    private UUID categoryId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "CategoryId", insertable = false, updatable = false)
    private Category category;

    @Column(name = "BrandId", nullable = false)
    private UUID brandId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "BrandId", insertable = false, updatable = false)
    private Brand brand;

    @Column(name = "Price", nullable = false, precision = 12, scale = 2)
    private BigDecimal price = BigDecimal.ZERO;

    @Column(name = "PriceId", nullable = false, unique = true)
    private UUID priceId = UUID.randomUUID();

    @Column(name = "PriceSourceReference", length = 200)
    private String priceSourceReference;

    @Column(name = "StockSourceReference", length = 200)
    private String stockSourceReference;

    @Column(name = "CompatibilitySourceReference", length = 200)
    private String compatibilitySourceReference;

    @Column(name = "SupplierConfirmedAt")
    private OffsetDateTime supplierConfirmedAt;

    @Column(name = "ApplicationNotes", columnDefinition = "text")
    private String applicationNotes;

    @Column(name = "WeightKg", precision = 9, scale = 3)
    private BigDecimal weightKg;

    @Column(name = "HeightCm", precision = 9, scale = 2)
    private BigDecimal heightCm;

    @Column(name = "WidthCm", precision = 9, scale = 2)
    private BigDecimal widthCm;

    @Column(name = "LengthCm", precision = 9, scale = 2)
    private BigDecimal lengthCm;

    @Column(name = "Published", nullable = false)
    private boolean published;

    @Column(name = "Inactive", nullable = false)
    private boolean inactive;

    @Column(name = "CatalogVisible", nullable = false)
    private boolean catalogVisible;

    @Column(name = "VehicleMake", length = 60)
    private String vehicleMake;

    @Column(name = "VehicleMakeSlug", length = 80)
    private String vehicleMakeSlug;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "VehicleFamilies", nullable = false, columnDefinition = "text[]")
    private String[] vehicleFamilies = new String[0];

    @Column(name = "CreatedAt", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);

    @OneToOne(mappedBy = "product", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private InventoryItem inventory;

    @OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("sortOrder ASC")
    private List<ProductImage> images = new ArrayList<>();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }
    public String getManufacturerCode() { return manufacturerCode; }
    public void setManufacturerCode(String manufacturerCode) { this.manufacturerCode = manufacturerCode; }
    public String getShortDescription() { return shortDescription; }
    public void setShortDescription(String shortDescription) { this.shortDescription = shortDescription; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public UUID getCategoryId() { return categoryId; }
    public void setCategoryId(UUID categoryId) { this.categoryId = categoryId; }
    public Category getCategory() { return category; }
    public void setCategory(Category category) {
        this.category = category;
        if (category != null) {
            this.categoryId = category.getId();
        }
    }
    public UUID getBrandId() { return brandId; }
    public void setBrandId(UUID brandId) { this.brandId = brandId; }
    public Brand getBrand() { return brand; }
    public void setBrand(Brand brand) {
        this.brand = brand;
        if (brand != null) {
            this.brandId = brand.getId();
        }
    }
    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal price) { this.price = price; }
    public UUID getPriceId() { return priceId; }
    public void setPriceId(UUID priceId) { this.priceId = priceId; }
    public String getPriceSourceReference() { return priceSourceReference; }
    public void setPriceSourceReference(String priceSourceReference) { this.priceSourceReference = priceSourceReference; }
    public String getStockSourceReference() { return stockSourceReference; }
    public void setStockSourceReference(String stockSourceReference) { this.stockSourceReference = stockSourceReference; }
    public String getCompatibilitySourceReference() { return compatibilitySourceReference; }
    public void setCompatibilitySourceReference(String compatibilitySourceReference) { this.compatibilitySourceReference = compatibilitySourceReference; }
    public OffsetDateTime getSupplierConfirmedAt() { return supplierConfirmedAt; }
    public void setSupplierConfirmedAt(OffsetDateTime supplierConfirmedAt) { this.supplierConfirmedAt = supplierConfirmedAt; }
    public String getApplicationNotes() { return applicationNotes; }
    public void setApplicationNotes(String applicationNotes) { this.applicationNotes = applicationNotes; }
    public BigDecimal getWeightKg() { return weightKg; }
    public void setWeightKg(BigDecimal weightKg) { this.weightKg = weightKg; }
    public BigDecimal getHeightCm() { return heightCm; }
    public void setHeightCm(BigDecimal heightCm) { this.heightCm = heightCm; }
    public BigDecimal getWidthCm() { return widthCm; }
    public void setWidthCm(BigDecimal widthCm) { this.widthCm = widthCm; }
    public BigDecimal getLengthCm() { return lengthCm; }
    public void setLengthCm(BigDecimal lengthCm) { this.lengthCm = lengthCm; }
    public boolean isPublished() { return published; }
    public void setPublished(boolean published) { this.published = published; }
    public boolean isInactive() { return inactive; }
    public void setInactive(boolean inactive) { this.inactive = inactive; }
    public boolean isCatalogVisible() { return catalogVisible; }
    public void setCatalogVisible(boolean catalogVisible) { this.catalogVisible = catalogVisible; }
    public String getVehicleMake() { return vehicleMake; }
    public void setVehicleMake(String vehicleMake) { this.vehicleMake = vehicleMake; }
    public String getVehicleMakeSlug() { return vehicleMakeSlug; }
    public void setVehicleMakeSlug(String vehicleMakeSlug) { this.vehicleMakeSlug = vehicleMakeSlug; }
    public String[] getVehicleFamilies() { return vehicleFamilies; }
    public void setVehicleFamilies(String[] vehicleFamilies) { this.vehicleFamilies = vehicleFamilies != null ? vehicleFamilies : new String[0]; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public InventoryItem getInventory() { return inventory; }
    public void setInventory(InventoryItem inventory) {
        this.inventory = inventory;
        if (inventory != null) {
            inventory.setProductId(this.id);
            inventory.setProduct(this);
        }
    }
    public List<ProductImage> getImages() { return images; }
    public void setImages(List<ProductImage> images) { this.images = images; }
}
