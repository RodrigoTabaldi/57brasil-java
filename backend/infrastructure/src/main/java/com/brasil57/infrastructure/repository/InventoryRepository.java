package com.brasil57.infrastructure.repository;

import com.brasil57.domain.InventoryItem;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryRepository extends JpaRepository<InventoryItem, UUID> {
    @Modifying
    @Query(value = """
            UPDATE "Inventory"
            SET "Reserved" = "Reserved" + :qty
            WHERE "ProductId" = :productId AND ("OnHand" - "Reserved") >= :qty
            """, nativeQuery = true)
    int reserveStock(@Param("productId") UUID productId, @Param("qty") int qty);

    @Modifying
    @Query(value = """
            UPDATE "Inventory"
            SET "Reserved" = "Reserved" - :qty, "OnHand" = "OnHand" - :qty
            WHERE "ProductId" = :productId AND "Reserved" >= :qty AND "OnHand" >= :qty
            """, nativeQuery = true)
    int commitReservedStock(@Param("productId") UUID productId, @Param("qty") int qty);

    @Modifying
    @Query(value = """
            UPDATE "Inventory"
            SET "Reserved" = "Reserved" - :qty
            WHERE "ProductId" = :productId AND "Reserved" >= :qty
            """, nativeQuery = true)
    int releaseReservedStock(@Param("productId") UUID productId, @Param("qty") int qty);

    @Modifying
    @Query(value = """
            UPDATE "Inventory"
            SET "OnHand" = "OnHand" + :delta
            WHERE "ProductId" = :productId AND ("OnHand" + :delta) >= "Reserved" AND ("OnHand" + :delta) >= 0
            """, nativeQuery = true)
    int adjustOnHand(@Param("productId") UUID productId, @Param("delta") int delta);
}
