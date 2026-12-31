package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "AspNetUsers")
public class StoreUser {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "UserName", length = 256)
    private String userName;

    @Column(name = "NormalizedUserName", length = 256, unique = true)
    private String normalizedUserName;

    @Column(name = "Email", length = 256)
    private String email;

    @Column(name = "NormalizedEmail", length = 256, unique = true)
    private String normalizedEmail;

    @Column(name = "EmailConfirmed", nullable = false)
    private boolean emailConfirmed;

    @Column(name = "PasswordHash", columnDefinition = "text")
    private String passwordHash;

    @Column(name = "SecurityStamp", columnDefinition = "text")
    private String securityStamp = UUID.randomUUID().toString();

    @Column(name = "ConcurrencyStamp", columnDefinition = "text")
    private String concurrencyStamp = UUID.randomUUID().toString();

    @Column(name = "PhoneNumber", columnDefinition = "text")
    private String phoneNumber;

    @Column(name = "PhoneNumberConfirmed", nullable = false)
    private boolean phoneNumberConfirmed;

    @Column(name = "TwoFactorEnabled", nullable = false)
    private boolean twoFactorEnabled;

    @Column(name = "LockoutEnd")
    private OffsetDateTime lockoutEnd;

    @Column(name = "LockoutEnabled", nullable = false)
    private boolean lockoutEnabled = true;

    @Column(name = "AccessFailedCount", nullable = false)
    private int accessFailedCount;

    @Column(name = "FullName", nullable = false, length = 160)
    private String fullName = "";

    @Column(name = "Cpf", length = 11, unique = true)
    private String cpf;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getNormalizedUserName() { return normalizedUserName; }
    public void setNormalizedUserName(String normalizedUserName) { this.normalizedUserName = normalizedUserName; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getNormalizedEmail() { return normalizedEmail; }
    public void setNormalizedEmail(String normalizedEmail) { this.normalizedEmail = normalizedEmail; }
    public boolean isEmailConfirmed() { return emailConfirmed; }
    public void setEmailConfirmed(boolean emailConfirmed) { this.emailConfirmed = emailConfirmed; }
    public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public String getSecurityStamp() { return securityStamp; }
    public void setSecurityStamp(String securityStamp) { this.securityStamp = securityStamp; }
    public String getConcurrencyStamp() { return concurrencyStamp; }
    public void setConcurrencyStamp(String concurrencyStamp) { this.concurrencyStamp = concurrencyStamp; }
    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }
    public boolean isPhoneNumberConfirmed() { return phoneNumberConfirmed; }
    public void setPhoneNumberConfirmed(boolean phoneNumberConfirmed) { this.phoneNumberConfirmed = phoneNumberConfirmed; }
    public boolean isTwoFactorEnabled() { return twoFactorEnabled; }
    public void setTwoFactorEnabled(boolean twoFactorEnabled) { this.twoFactorEnabled = twoFactorEnabled; }
    public OffsetDateTime getLockoutEnd() { return lockoutEnd; }
    public void setLockoutEnd(OffsetDateTime lockoutEnd) { this.lockoutEnd = lockoutEnd; }
    public boolean isLockoutEnabled() { return lockoutEnabled; }
    public void setLockoutEnabled(boolean lockoutEnabled) { this.lockoutEnabled = lockoutEnabled; }
    public int getAccessFailedCount() { return accessFailedCount; }
    public void setAccessFailedCount(int accessFailedCount) { this.accessFailedCount = accessFailedCount; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public String getCpf() { return cpf; }
    public void setCpf(String cpf) { this.cpf = cpf; }
}
