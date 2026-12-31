package com.brasil57.infrastructure.repository;

import com.brasil57.domain.AuditLog;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {
    boolean existsByEntityIdAndAction(UUID entityId, String action);
    List<AuditLog> findByEntityIdAndActionStartingWithOrderByCreatedAtDesc(UUID entityId, String prefix);
}
