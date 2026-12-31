package com.brasil57.infrastructure.repository;

import com.brasil57.domain.Product;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, UUID> {
    Optional<Product> findBySlug(String slug);
    Optional<Product> findBySkuIgnoreCase(String sku);
    boolean existsBySlug(String slug);
    long countByPublishedTrue();
}
