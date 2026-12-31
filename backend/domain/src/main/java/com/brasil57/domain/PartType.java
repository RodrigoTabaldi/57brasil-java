package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "PartTypes")
public class PartType {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id;

    @Column(name = "Name", nullable = false, length = 160)
    private String name;

    @Column(name = "Slug", nullable = false, length = 180, unique = true)
    private String slug;

    @Column(name = "Group", nullable = false, length = 100)
    private String group;

    @Column(name = "GroupSlug", nullable = false, length = 120)
    private String groupSlug;

    @Column(name = "Status", nullable = false, length = 80)
    private String status;

    @Column(name = "ImageUrl", nullable = false, length = 300)
    private String imageUrl;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }
    public String getGroup() { return group; }
    public void setGroup(String group) { this.group = group; }
    public String getGroupSlug() { return groupSlug; }
    public void setGroupSlug(String groupSlug) { this.groupSlug = groupSlug; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getImageUrl() { return imageUrl; }
    public void setImageUrl(String imageUrl) { this.imageUrl = imageUrl; }
}
