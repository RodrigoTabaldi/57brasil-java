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
@Table(name = "AspNetUserTokens")
@IdClass(StoreUserToken.StoreUserTokenId.class)
public class StoreUserToken {
    @Id
    @Column(name = "UserId", nullable = false)
    private UUID userId;

    @Id
    @Column(name = "LoginProvider", nullable = false, columnDefinition = "text")
    private String loginProvider;

    @Id
    @Column(name = "Name", nullable = false, columnDefinition = "text")
    private String name;

    @Column(name = "Value", columnDefinition = "text")
    private String value;

    public StoreUserToken() {}
    public StoreUserToken(UUID userId, String loginProvider, String name, String value) {
        this.userId = userId;
        this.loginProvider = loginProvider;
        this.name = name;
        this.value = value;
    }

    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getLoginProvider() { return loginProvider; }
    public void setLoginProvider(String loginProvider) { this.loginProvider = loginProvider; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }

    public static class StoreUserTokenId implements Serializable {
        private UUID userId;
        private String loginProvider;
        private String name;

        public StoreUserTokenId() {}
        public StoreUserTokenId(UUID userId, String loginProvider, String name) {
            this.userId = userId;
            this.loginProvider = loginProvider;
            this.name = name;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof StoreUserTokenId that)) return false;
            return Objects.equals(userId, that.userId)
                    && Objects.equals(loginProvider, that.loginProvider)
                    && Objects.equals(name, that.name);
        }

        @Override
        public int hashCode() {
            return Objects.hash(userId, loginProvider, name);
        }
    }
}
