package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "VehicleVersions")
public class VehicleVersion {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "ModelId", nullable = false)
    private UUID modelId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ModelId", insertable = false, updatable = false)
    private VehicleModel model;

    @Column(name = "Name", nullable = false, length = 160)
    private String name;

    @Column(name = "StartYear", nullable = false)
    private int startYear;

    @Column(name = "EndYear", nullable = false)
    private int endYear;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getModelId() { return modelId; }
    public void setModelId(UUID modelId) { this.modelId = modelId; }
    public VehicleModel getModel() { return model; }
    public void setModel(VehicleModel model) {
        this.model = model;
        if (model != null) this.modelId = model.getId();
    }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public int getStartYear() { return startYear; }
    public void setStartYear(int startYear) { this.startYear = startYear; }
    public int getEndYear() { return endYear; }
    public void setEndYear(int endYear) { this.endYear = endYear; }
}
