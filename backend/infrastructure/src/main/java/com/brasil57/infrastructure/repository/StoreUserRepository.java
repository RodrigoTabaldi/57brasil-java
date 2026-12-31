package com.brasil57.infrastructure.repository;

import com.brasil57.domain.StoreUser;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StoreUserRepository extends JpaRepository<StoreUser, UUID> {
    Optional<StoreUser> findByNormalizedEmail(String normalizedEmail);
    Optional<StoreUser> findByNormalizedUserName(String normalizedUserName);
    boolean existsByCpf(String cpf);

    @Query("SELECT u.securityStamp FROM StoreUser u WHERE u.id = :id")
    Optional<String> findSecurityStampById(@Param("id") UUID id);

    @Query(value = """
            SELECT u.* FROM "AspNetUsers" u
            INNER JOIN "AspNetUserRoles" ur ON ur."UserId" = u."Id"
            INNER JOIN "AspNetRoles" r ON r."Id" = ur."RoleId"
            WHERE r."NormalizedName" = :normalizedRoleName
            """, nativeQuery = true)
    List<StoreUser> findUsersInRole(@Param("normalizedRoleName") String normalizedRoleName);
}
