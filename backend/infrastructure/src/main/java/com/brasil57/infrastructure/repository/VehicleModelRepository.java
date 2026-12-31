package com.brasil57.infrastructure.repository;

import com.brasil57.domain.VehicleModel;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VehicleModelRepository extends JpaRepository<VehicleModel, UUID> {
    List<VehicleModel> findByMakeIdOrderByNameAsc(UUID makeId);
}
