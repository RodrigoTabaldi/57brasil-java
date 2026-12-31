package com.brasil57.infrastructure.repository;

import com.brasil57.domain.StoreUserRole;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StoreUserRoleRepository extends JpaRepository<StoreUserRole, StoreUserRole.StoreUserRoleId> {
    @Query(value = """
            SELECT r."Name" FROM "AspNetRoles" r
            INNER JOIN "AspNetUserRoles" ur ON ur."RoleId" = r."Id"
            WHERE ur."UserId" = :userId
            """, nativeQuery = true)
    List<String> findRoleNamesByUserId(@Param("userId") UUID userId);
}
