package com.brasil57.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Entity
@Table(name = "PaymentNotifications")
public class PaymentNotification {
    @Id
    @Column(name = "Id", nullable = false)
    private UUID id = UUID.randomUUID();

    @Column(name = "RequestId", nullable = false, length = 100, unique = true)
    private String requestId;

    @Column(name = "PaymentId", nullable = false, length = 80)
    private String paymentId;

    @Column(name = "ReceivedAt", nullable = false)
    private OffsetDateTime receivedAt = OffsetDateTime.now(ZoneOffset.UTC);

    @Column(name = "NextAttemptAt", nullable = false)
    private OffsetDateTime nextAttemptAt = OffsetDateTime.now(ZoneOffset.UTC);

    @Column(name = "LeaseUntil")
    private OffsetDateTime leaseUntil;

    @Column(name = "ProcessedAt")
    private OffsetDateTime processedAt;

    @Column(name = "Attempts", nullable = false)
    private int attempts;

    @Column(name = "Outcome", length = 40)
    private String outcome;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public String getRequestId() { return requestId; }
    public void setRequestId(String requestId) { this.requestId = requestId; }
    public String getPaymentId() { return paymentId; }
    public void setPaymentId(String paymentId) { this.paymentId = paymentId; }
    public OffsetDateTime getReceivedAt() { return receivedAt; }
    public void setReceivedAt(OffsetDateTime receivedAt) { this.receivedAt = receivedAt; }
    public OffsetDateTime getNextAttemptAt() { return nextAttemptAt; }
    public void setNextAttemptAt(OffsetDateTime nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }
    public OffsetDateTime getLeaseUntil() { return leaseUntil; }
    public void setLeaseUntil(OffsetDateTime leaseUntil) { this.leaseUntil = leaseUntil; }
    public OffsetDateTime getProcessedAt() { return processedAt; }
    public void setProcessedAt(OffsetDateTime processedAt) { this.processedAt = processedAt; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public String getOutcome() { return outcome; }
    public void setOutcome(String outcome) { this.outcome = outcome; }
}
