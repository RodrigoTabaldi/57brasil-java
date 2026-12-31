package com.brasil57.infrastructure.repository;

import com.brasil57.domain.StoreUserToken;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StoreUserTokenRepository extends JpaRepository<StoreUserToken, StoreUserToken.StoreUserTokenId> {
    Optional<StoreUserToken> findByUserIdAndLoginProviderAndName(UUID userId, String loginProvider, String name);
}
