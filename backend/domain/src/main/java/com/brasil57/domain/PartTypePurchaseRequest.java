package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Entity
@Table(name = "PartTypePurchaseRequests")
public class PartTypePurchaseRequest {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "UserId", nullable = false)
    private UUID userId;

    @Column(name = "PartTypeId", nullable = false)
    private UUID partTypeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "PartTypeId", insertable = false, updatable = false)
    private PartType partType;

    @Column(name = "Quantity", nullable = false)
    private int quantity = 1;

    @Column(name = "Status", nullable = false, length = 40)
    private String status = "pending";

    @Column(name = "CreatedAt", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getPartTypeId() { return partTypeId; }
    public void setPartTypeId(UUID partTypeId) { this.partTypeId = partTypeId; }
    public PartType getPartType() { return partType; }
    public void setPartType(PartType partType) { this.partType = partType; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
}
