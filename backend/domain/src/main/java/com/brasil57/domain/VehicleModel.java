package com.brasil57.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "VehicleModels")
public class VehicleModel {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "MakeId", nullable = false)
    private UUID makeId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "MakeId", insertable = false, updatable = false)
    private VehicleMake make;

    @Column(name = "Name", nullable = false, length = 120)
    private String name;

    @OneToMany(mappedBy = "model", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<VehicleVersion> versions = new ArrayList<>();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getMakeId() { return makeId; }
    public void setMakeId(UUID makeId) { this.makeId = makeId; }
    public VehicleMake getMake() { return make; }
    public void setMake(VehicleMake make) {
        this.make = make;
        if (make != null) this.makeId = make.getId();
    }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public List<VehicleVersion> getVersions() { return versions; }
    public void setVersions(List<VehicleVersion> versions) { this.versions = versions; }
}
