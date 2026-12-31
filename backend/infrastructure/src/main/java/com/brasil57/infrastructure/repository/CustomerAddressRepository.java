package com.brasil57.infrastructure.repository;

import com.brasil57.domain.CustomerAddress;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CustomerAddressRepository extends JpaRepository<CustomerAddress, UUID> {
    List<CustomerAddress> findTop50ByUserIdOrderByIsDefaultDescRecipientAsc(UUID userId);
    Optional<CustomerAddress> findByIdAndUserId(UUID id, UUID userId);

    @Modifying
    @Query(value = """
            UPDATE "CustomerAddresses" SET "IsDefault" = false WHERE "UserId" = :userId AND "IsDefault" = true
            """, nativeQuery = true)
    int clearDefaultForUser(@Param("userId") UUID userId);

    @Modifying
    @Query(value = """
            UPDATE "CustomerAddresses" SET "IsDefault" = false WHERE "UserId" = :userId AND "Id" <> :excludeId AND "IsDefault" = true
            """, nativeQuery = true)
    int clearDefaultForUserExcept(@Param("userId") UUID userId, @Param("excludeId") UUID excludeId);

    @Modifying
    @Query(value = """
            DELETE FROM "CustomerAddresses" WHERE "Id" = :id AND "UserId" = :userId
            """, nativeQuery = true)
    int deleteByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);
}
