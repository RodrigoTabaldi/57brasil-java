package com.brasil57.infrastructure.repository;

import com.brasil57.domain.PaymentEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentEventRepository extends JpaRepository<PaymentEvent, UUID> {
    boolean existsByProviderAndProviderEventIdAndProcessedAtIsNotNull(String provider, String providerEventId);
}
