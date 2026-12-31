package com.brasil57.infrastructure.repository;

import com.brasil57.domain.Payment;
import com.brasil57.domain.PaymentStatus;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {
    Optional<Payment> findByProviderAndIdempotencyKey(String provider, String idempotencyKey);
    Optional<Payment> findByProviderAndProviderPaymentId(String provider, String providerPaymentId);
    Optional<Payment> findByIdAndProvider(UUID id, String provider);
    boolean existsByOrderIdAndStatusIn(UUID orderId, Collection<PaymentStatus> statuses);
}
