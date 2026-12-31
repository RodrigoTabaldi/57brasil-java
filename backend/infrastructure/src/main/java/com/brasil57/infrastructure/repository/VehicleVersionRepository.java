package com.brasil57.infrastructure.repository;

import com.brasil57.domain.VehicleVersion;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VehicleVersionRepository extends JpaRepository<VehicleVersion, UUID> {
    List<VehicleVersion> findByModelIdOrderByNameAsc(UUID modelId);
}
