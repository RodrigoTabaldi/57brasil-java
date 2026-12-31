package com.brasil57.infrastructure.repository;

import com.brasil57.domain.VehicleMake;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VehicleMakeRepository extends JpaRepository<VehicleMake, UUID> {
    List<VehicleMake> findAllByOrderByNameAsc();
}
