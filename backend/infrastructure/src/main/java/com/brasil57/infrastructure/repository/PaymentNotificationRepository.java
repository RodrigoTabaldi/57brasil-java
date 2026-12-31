package com.brasil57.infrastructure.repository;

import com.brasil57.domain.PaymentNotification;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentNotificationRepository extends JpaRepository<PaymentNotification, UUID> {
    long countByRequestIdAndPaymentId(String requestId, String paymentId);
}
