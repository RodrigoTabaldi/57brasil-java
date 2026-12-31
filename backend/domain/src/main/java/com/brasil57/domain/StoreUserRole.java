package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "AspNetUserRoles")
@IdClass(StoreUserRole.StoreUserRoleId.class)
public class StoreUserRole {
    @Id
    @Column(name = "UserId", nullable = false)
    private UUID userId;

    @Id
    @Column(name = "RoleId", nullable = false)
    private UUID roleId;

    public StoreUserRole() {}
    public StoreUserRole(UUID userId, UUID roleId) {
        this.userId = userId;
        this.roleId = roleId;
    }

    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getRoleId() { return roleId; }
    public void setRoleId(UUID roleId) { this.roleId = roleId; }

    public static class StoreUserRoleId implements Serializable {
        private UUID userId;
        private UUID roleId;

        public StoreUserRoleId() {}
        public StoreUserRoleId(UUID userId, UUID roleId) {
            this.userId = userId;
            this.roleId = roleId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof StoreUserRoleId that)) return false;
            return Objects.equals(userId, that.userId) && Objects.equals(roleId, that.roleId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, roleId);
        }
    }
}
