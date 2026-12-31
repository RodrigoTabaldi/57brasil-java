package com.brasil57.infrastructure.repository;

import com.brasil57.domain.ProductApplication;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductApplicationRepository extends JpaRepository<ProductApplication, ProductApplication.ProductApplicationId> {
    boolean existsByProductId(UUID productId);
}
