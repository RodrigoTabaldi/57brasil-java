package com.brasil57.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "Orders")
public class Order {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "CartId", nullable = false)
    private UUID cartId;

    @Column(name = "IdempotencyKey", nullable = false, length = 100, unique = true)
    private String idempotencyKey;

    @Column(name = "RequestHash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "BuyerEmail", nullable = false, length = 254)
    private String buyerEmail;

    @Column(name = "BuyerAccountId")
    private UUID buyerAccountId;

    @Column(name = "BuyerName", columnDefinition = "text")
    private String buyerName;

    @Column(name = "BuyerPhone", columnDefinition = "text")
    private String buyerPhone;

    @Column(name = "ShippingCep", columnDefinition = "text")
    private String shippingCep;

    @Column(name = "ShippingStreet", columnDefinition = "text")
    private String shippingStreet;

    @Column(name = "ShippingNumber", columnDefinition = "text")
    private String shippingNumber;

    @Column(name = "ShippingComplement", columnDefinition = "text")
    private String shippingComplement;

    @Column(name = "ShippingNeighborhood", columnDefinition = "text")
    private String shippingNeighborhood;

    @Column(name = "ShippingCity", columnDefinition = "text")
    private String shippingCity;

    @Column(name = "ShippingState", columnDefinition = "text")
    private String shippingState;

    @Column(name = "ShippingAddress", columnDefinition = "text")
    private String shippingAddress;

    @Enumerated(EnumType.STRING)
    @Column(name = "Status", nullable = false, length = 32)
    private OrderStatus status = OrderStatus.AwaitingPayment;

    @Enumerated(EnumType.STRING)
    @Column(name = "SupplierStatus", nullable = false, length = 32)
    private SupplierStatus supplierStatus = SupplierStatus.NotRequested;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @OrderBy("createdAt DESC")
    private List<SupplierConfirmationEvent> supplierEvents = new ArrayList<>();

    @Column(name = "ItemsTotal", nullable = false, precision = 12, scale = 2)
    private BigDecimal itemsTotal = BigDecimal.ZERO;

    @Column(name = "ShippingTotal", nullable = false, precision = 12, scale = 2)
    private BigDecimal shippingTotal = BigDecimal.ZERO;

    @Column(name = "ShippingServiceId", length = 80)
    private String shippingServiceId;

    @Column(name = "ShippingServiceName", length = 200)
    private String shippingServiceName;

    @Column(name = "ShippingDeliveryDays")
    private Integer shippingDeliveryDays;

    @Column(name = "Dropshipping", nullable = false)
    private boolean dropshipping;

    @Column(name = "ProviderPaymentId", length = 80, unique = true)
    private String providerPaymentId;

    @Column(name = "PaidAt")
    private OffsetDateTime paidAt;

    @Column(name = "CreatedAt", nullable = false)
    private OffsetDateTime createdAt = OffsetDateTime.now(ZoneOffset.UTC);

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<OrderItem> items = new ArrayList<>();

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getCartId() { return cartId; }
    public void setCartId(UUID cartId) { this.cartId = cartId; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public void setIdempotencyKey(String idempotencyKey) { this.idempotencyKey = idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public void setRequestHash(String requestHash) { this.requestHash = requestHash; }
    public String getBuyerEmail() { return buyerEmail; }
    public void setBuyerEmail(String buyerEmail) { this.buyerEmail = buyerEmail; }
    public UUID getBuyerAccountId() { return buyerAccountId; }
    public void setBuyerAccountId(UUID buyerAccountId) { this.buyerAccountId = buyerAccountId; }
    public String getBuyerName() { return buyerName; }
    public void setBuyerName(String buyerName) { this.buyerName = buyerName; }
    public String getBuyerPhone() { return buyerPhone; }
    public void setBuyerPhone(String buyerPhone) { this.buyerPhone = buyerPhone; }
    public String getShippingCep() { return shippingCep; }
    public void setShippingCep(String shippingCep) { this.shippingCep = shippingCep; }
    public String getShippingStreet() { return shippingStreet; }
    public void setShippingStreet(String shippingStreet) { this.shippingStreet = shippingStreet; }
    public String getShippingNumber() { return shippingNumber; }
    public void setShippingNumber(String shippingNumber) { this.shippingNumber = shippingNumber; }
    public String getShippingComplement() { return shippingComplement; }
    public void setShippingComplement(String shippingComplement) { this.shippingComplement = shippingComplement; }
    public String getShippingNeighborhood() { return shippingNeighborhood; }
    public void setShippingNeighborhood(String shippingNeighborhood) { this.shippingNeighborhood = shippingNeighborhood; }
    public String getShippingCity() { return shippingCity; }
    public void setShippingCity(String shippingCity) { this.shippingCity = shippingCity; }
    public String getShippingState() { return shippingState; }
    public void setShippingState(String shippingState) { this.shippingState = shippingState; }
    public String getShippingAddress() { return shippingAddress; }
    public void setShippingAddress(String shippingAddress) { this.shippingAddress = shippingAddress; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public SupplierStatus getSupplierStatus() { return supplierStatus; }
    public void setSupplierStatus(SupplierStatus supplierStatus) { this.supplierStatus = supplierStatus; }
    public List<SupplierConfirmationEvent> getSupplierEvents() { return supplierEvents; }
    public void setSupplierEvents(List<SupplierConfirmationEvent> supplierEvents) { this.supplierEvents = supplierEvents; }
    public BigDecimal getItemsTotal() { return itemsTotal; }
    public void setItemsTotal(BigDecimal itemsTotal) { this.itemsTotal = itemsTotal; }
    public BigDecimal getShippingTotal() { return shippingTotal; }
    public void setShippingTotal(BigDecimal shippingTotal) { this.shippingTotal = shippingTotal; }
    public String getShippingServiceId() { return shippingServiceId; }
    public void setShippingServiceId(String shippingServiceId) { this.shippingServiceId = shippingServiceId; }
    public String getShippingServiceName() { return shippingServiceName; }
    public void setShippingServiceName(String shippingServiceName) { this.shippingServiceName = shippingServiceName; }
    public Integer getShippingDeliveryDays() { return shippingDeliveryDays; }
    public void setShippingDeliveryDays(Integer shippingDeliveryDays) { this.shippingDeliveryDays = shippingDeliveryDays; }
    public boolean isDropshipping() { return dropshipping; }
    public void setDropshipping(boolean dropshipping) { this.dropshipping = dropshipping; }
    public String getProviderPaymentId() { return providerPaymentId; }
    public void setProviderPaymentId(String providerPaymentId) { this.providerPaymentId = providerPaymentId; }
    public OffsetDateTime getPaidAt() { return paidAt; }
    public void setPaidAt(OffsetDateTime paidAt) { this.paidAt = paidAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public List<OrderItem> getItems() { return items; }
    public void setItems(List<OrderItem> items) { this.items = items; }
}
