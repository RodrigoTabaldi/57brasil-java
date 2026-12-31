package com.brasil57.infrastructure.repository;

import com.brasil57.domain.StoreRole;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StoreRoleRepository extends JpaRepository<StoreRole, UUID> {
    Optional<StoreRole> findByNormalizedName(String normalizedName);
}
