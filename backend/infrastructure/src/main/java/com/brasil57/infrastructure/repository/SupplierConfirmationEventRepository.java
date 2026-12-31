package com.brasil57.infrastructure.repository;

import com.brasil57.domain.SupplierConfirmationEvent;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupplierConfirmationEventRepository extends JpaRepository<SupplierConfirmationEvent, UUID> {
    List<SupplierConfirmationEvent> findByOrderIdOrderByCreatedAtDesc(UUID orderId);
}
