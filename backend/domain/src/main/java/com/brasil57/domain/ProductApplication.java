package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "ProductApplications")
@IdClass(ProductApplication.ProductApplicationId.class)
public class ProductApplication {
    @Id
    @Column(name = "ProductId", nullable = false)
    private UUID productId;

    @Id
    @Column(name = "VehicleVersionId", nullable = false)
    private UUID vehicleVersionId;

    @Id
    @Column(name = "StartYear", nullable = false)
    private int startYear;

    @Id
    @Column(name = "EndYear", nullable = false)
    private int endYear;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ProductId", insertable = false, updatable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "VehicleVersionId", insertable = false, updatable = false)
    private VehicleVersion vehicleVersion;

    @Column(name = "Restriction", length = 500)
    private String restriction;

    public UUID getProductId() { return productId; }
    public void setProductId(UUID productId) { this.productId = productId; }
    public UUID getVehicleVersionId() { return vehicleVersionId; }
    public void setVehicleVersionId(UUID vehicleVersionId) { this.vehicleVersionId = vehicleVersionId; }
    public int getStartYear() { return startYear; }
    public void setStartYear(int startYear) { this.startYear = startYear; }
    public int getEndYear() { return endYear; }
    public void setEndYear(int endYear) { this.endYear = endYear; }
    public Product getProduct() { return product; }
    public void setProduct(Product product) {
        this.product = product;
        if (product != null) this.productId = product.getId();
    }
    public VehicleVersion getVehicleVersion() { return vehicleVersion; }
    public void setVehicleVersion(VehicleVersion vehicleVersion) {
        this.vehicleVersion = vehicleVersion;
        if (vehicleVersion != null) this.vehicleVersionId = vehicleVersion.getId();
    }
    public String getRestriction() { return restriction; }
    public void setRestriction(String restriction) { this.restriction = restriction; }

    public static class ProductApplicationId implements Serializable {
        private UUID productId;
        private UUID vehicleVersionId;
        private int startYear;
        private int endYear;

        public ProductApplicationId() {}
        public ProductApplicationId(UUID productId, UUID vehicleVersionId, int startYear, int endYear) {
            this.productId = productId;
            this.vehicleVersionId = vehicleVersionId;
            this.startYear = startYear;
            this.endYear = endYear;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ProductApplicationId that)) return false;
            return startYear == that.startYear && endYear == that.endYear
                    && Objects.equals(productId, that.productId)
                    && Objects.equals(vehicleVersionId, that.vehicleVersionId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(productId, vehicleVersionId, startYear, endYear);
        }
    }
}
