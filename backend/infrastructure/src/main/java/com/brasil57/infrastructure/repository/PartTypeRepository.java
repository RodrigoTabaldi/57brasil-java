package com.brasil57.infrastructure.repository;

import com.brasil57.domain.PartType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PartTypeRepository extends JpaRepository<PartType, UUID> {
    Optional<PartType> findBySlug(String slug);
}
