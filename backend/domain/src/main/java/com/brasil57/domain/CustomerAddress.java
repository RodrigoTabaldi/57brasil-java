package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "CustomerAddresses")
public class CustomerAddress {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "UserId", nullable = false)
    private UUID userId;

    @Column(name = "Recipient", nullable = false, length = 160)
    private String recipient = "";

    @Column(name = "Cpf", length = 11)
    private String cpf;

    @Column(name = "Phone", nullable = false, length = 11)
    private String phone = "";

    @Column(name = "Cep", nullable = false, length = 8)
    private String cep = "";

    @Column(name = "Street", nullable = false, length = 200)
    private String street = "";

    @Column(name = "Number", nullable = false, length = 30)
    private String number = "";

    @Column(name = "Complement", length = 100)
    private String complement;

    @Column(name = "Neighborhood", nullable = false, length = 100)
    private String neighborhood = "";

    @Column(name = "City", nullable = false, length = 100)
    private String city = "";

    @Column(name = "State", nullable = false, length = 2)
    private String state = "";

    @Column(name = "IsDefault", nullable = false)
    private boolean isDefault;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public String getRecipient() { return recipient; }
    public void setRecipient(String recipient) { this.recipient = recipient; }
    public String getCpf() { return cpf; }
    public void setCpf(String cpf) { this.cpf = cpf; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getCep() { return cep; }
    public void setCep(String cep) { this.cep = cep; }
    public String getStreet() { return street; }
    public void setStreet(String street) { this.street = street; }
    public String getNumber() { return number; }
    public void setNumber(String number) { this.number = number; }
    public String getComplement() { return complement; }
    public void setComplement(String complement) { this.complement = complement; }
    public String getNeighborhood() { return neighborhood; }
    public void setNeighborhood(String neighborhood) { this.neighborhood = neighborhood; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public boolean isDefault() { return isDefault; }
    public void setDefault(boolean aDefault) { isDefault = aDefault; }
}
