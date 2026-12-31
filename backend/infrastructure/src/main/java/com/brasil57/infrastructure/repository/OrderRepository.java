package com.brasil57.infrastructure.repository;

import com.brasil57.domain.Order;
import com.brasil57.domain.OrderStatus;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, UUID> {
    Optional<Order> findByIdempotencyKey(String idempotencyKey);
    Optional<Order> findByIdAndBuyerAccountId(UUID id, UUID buyerAccountId);
    long countByStatus(OrderStatus status);
}
