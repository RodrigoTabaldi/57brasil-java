package com.brasil57.infrastructure.repository;

import com.brasil57.domain.PartTypePurchaseRequest;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PartTypePurchaseRequestRepository extends JpaRepository<PartTypePurchaseRequest, UUID> {
}
