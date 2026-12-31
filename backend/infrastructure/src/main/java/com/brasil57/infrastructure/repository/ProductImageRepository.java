package com.brasil57.infrastructure.repository;

import com.brasil57.domain.ProductImage;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductImageRepository extends JpaRepository<ProductImage, UUID> {
    List<ProductImage> findByProductIdOrderBySortOrderAsc(UUID productId);
    Optional<ProductImage> findByIdAndProductId(UUID id, UUID productId);
}
