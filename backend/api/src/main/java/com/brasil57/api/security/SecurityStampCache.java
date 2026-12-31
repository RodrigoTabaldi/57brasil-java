package com.brasil57.api.security;

import com.brasil57.infrastructure.repository.StoreUserRepository;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * Short-TTL cache for user security stamps backed by Redis, with graceful
 * degradation to the primary database and an in-memory fallback when Redis is
 * not configured.
 */
@Component
public class SecurityStampCache {
    private static final Logger log = LoggerFactory.getLogger(SecurityStampCache.class);
    private static final String KEY_PREFIX = "security:stamp:v1:";
    private static final Duration DEFAULT_TTL = Duration.ofSeconds(20);

    private record MemoryEntry(String stamp, long expiresAtNanos) {}

    private final StringRedisTemplate redisTemplate;
    private final StoreUserRepository userRepository;
    private final Duration ttl;
    private final ConcurrentHashMap<UUID, MemoryEntry> memoryFallback = new ConcurrentHashMap<>();

    @Autowired
    public SecurityStampCache(
            @Nullable StringRedisTemplate redisTemplate,
            StoreUserRepository userRepository,
            @Value("${brasil57.security.stamp-cache-ttl-seconds:20}") long ttlSeconds) {
        this.redisTemplate = redisTemplate;
        this.userRepository = userRepository;
        this.ttl = ttlSeconds > 0 ? Duration.ofSeconds(ttlSeconds) : DEFAULT_TTL;
    }

    public SecurityStampCache(@Nullable StringRedisTemplate redisTemplate, StoreUserRepository userRepository) {
        this(redisTemplate, userRepository, DEFAULT_TTL.toSeconds());
    }

    @Nullable
    public String getSecurityStamp(UUID userId) {
        if (userId == null) {
            return null;
        }
        if (redisTemplate == null) {
            return getWithMemoryFallback(userId);
        }

        String key = cacheKey(userId);
        boolean redisAvailable = true;
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return cached;
            }
        } catch (Exception ex) {
            redisAvailable = false;
            log.warn("Falha ao ler cache de security stamp no Redis; consultando banco primário.", ex);
        }

        String stamp = userRepository.findSecurityStampById(userId).orElse(null);
        if (stamp != null && redisAvailable) {
            try {
                redisTemplate.opsForValue().set(key, stamp, ttl);
            } catch (Exception ex) {
                log.warn("Falha ao gravar cache de security stamp no Redis.", ex);
            }
        }
        return stamp;
    }

    public void put(UUID userId, @Nullable String securityStamp) {
        if (userId == null || securityStamp == null) {
            return;
        }
        if (redisTemplate == null) {
            memoryFallback.put(userId, new MemoryEntry(securityStamp, System.nanoTime() + ttl.toNanos()));
            return;
        }
        try {
            redisTemplate.opsForValue().set(cacheKey(userId), securityStamp, ttl);
        } catch (Exception ex) {
            log.warn("Falha ao atualizar cache de security stamp no Redis.", ex);
        }
    }

    public void invalidate(@Nullable UUID userId) {
        if (userId == null) {
            return;
        }
        memoryFallback.remove(userId);
        if (redisTemplate == null) {
            return;
        }
        try {
            redisTemplate.delete(cacheKey(userId));
        } catch (Exception ex) {
            log.warn("Não foi possível invalidar cache de security stamp; TTL máximo de {} segundos.", ttl.toSeconds(), ex);
        }
    }

    @Nullable
    private String getWithMemoryFallback(UUID userId) {
        MemoryEntry entry = memoryFallback.get(userId);
        if (entry != null) {
            if (entry.expiresAtNanos() - System.nanoTime() > 0) {
                return entry.stamp();
            }
            memoryFallback.remove(userId, entry);
        }
        String stamp = userRepository.findSecurityStampById(userId).orElse(null);
        if (stamp != null) {
            memoryFallback.put(userId, new MemoryEntry(stamp, System.nanoTime() + ttl.toNanos()));
        }
        return stamp;
    }

    static String cacheKey(UUID userId) {
        return KEY_PREFIX + userId;
    }
}
