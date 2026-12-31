package com.brasil57.infrastructure.repository;

import com.brasil57.domain.CartOperation;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartOperationRepository extends JpaRepository<CartOperation, UUID> {
    Optional<CartOperation> findByUserIdAndKey(UUID userId, String key);

    @Modifying
    @Query(value = """
            DELETE FROM "CartOperations" WHERE "UserId" = :userId AND "CreatedAt" < :cutoff
            """, nativeQuery = true)
    int deleteOlderThan(@Param("userId") UUID userId, @Param("cutoff") OffsetDateTime cutoff);
}
