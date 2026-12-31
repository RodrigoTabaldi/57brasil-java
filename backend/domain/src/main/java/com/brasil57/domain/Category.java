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
@Table(name = "Categories")
public class Category {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "Name", nullable = false, length = 120)
    private String name;

    @Column(name = "Slug", nullable = false, length = 140, unique = true)
    private String slug;

    @Column(name = "ParentId")
    private UUID parentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ParentId", insertable = false, updatable = false)
    private Category parent;

    @Column(name = "Active", nullable = false)
    private boolean active = true;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public UUID getParentId() { return parentId; }
    public void setParentId(UUID parentId) { this.parentId = parentId; }
    public Category getParent() { return parent; }
    public void setParent(Category parent) {
        this.parent = parent;
        this.parentId = parent != null ? parent.getId() : null;
    }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
