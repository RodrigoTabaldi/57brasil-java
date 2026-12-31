package com.brasil57.infrastructure.repository;

import com.brasil57.domain.ProductPurchaseRequest;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductPurchaseRequestRepository extends JpaRepository<ProductPurchaseRequest, UUID> {
}
