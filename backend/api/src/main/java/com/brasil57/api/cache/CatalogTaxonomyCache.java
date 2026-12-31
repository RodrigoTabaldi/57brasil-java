package com.brasil57.api.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

@Component
public class CatalogTaxonomyCache {
    private static final Logger log = LoggerFactory.getLogger(CatalogTaxonomyCache.class);

    public static final String CATEGORIES_KEY = "catalog:categories:v1";
    public static final String BRANDS_KEY = "catalog:brands:v1";
    public static final String DISCOVERY_GROUPS_KEY = "catalog:discovery-groups:v1";
    public static final String DISCOVERY_CATEGORIES_KEY = "catalog:discovery-categories:v1";
    public static final String DISCOVERY_BRANDS_KEY = "catalog:discovery-brands:v1";
    public static final String DISCOVERY_MAKES_KEY = "catalog:discovery-makes:v1";
    public static final String PRODUCT_FACETS_ALL_KEY = "catalog:product-facets:v1:all";

    private static final Duration DEFAULT_TTL = Duration.ofSeconds(60);
    private static final ReentrantLock[] LOCK_STRIPES = new ReentrantLock[256];
    static {
        for (int i = 0; i < LOCK_STRIPES.length; i++) {
            LOCK_STRIPES[i] = new ReentrantLock();
        }
    }

    private record MemoryEntry(String json, long expiresAtNanos) {}

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, MemoryEntry> memoryFallback = new ConcurrentHashMap<>();

    public CatalogTaxonomyCache(@Nullable StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public static String discoveryPageKey(String q, String group, String brand, String make, int page, String side, String sort) {
        String raw = norm(q) + "|" + norm(group) + "|" + norm(brand) + "|" + norm(make)
                + "|" + norm(side) + "|" + norm(sort) + "|" + page;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return "catalog:discovery-page:v2:" + HexFormat.of().withUpperCase().formatHex(hash);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    public <T> T getOrLoad(String key, TypeReference<T> typeRef, Supplier<T> loader) {
        return getOrLoad(key, typeRef, loader, DEFAULT_TTL);
    }

    public <T> T getOrLoad(String key, TypeReference<T> typeRef, Supplier<T> loader, Duration ttl) {
        ReadResult<T> first = tryRead(key, typeRef);
        if (first.hit()) return first.value();

        int stripe = Math.floorMod(key.hashCode(), LOCK_STRIPES.length);
        ReentrantLock gate = LOCK_STRIPES[stripe];
        gate.lock();
        try {
            boolean available = first.available();
            if (available) {
                ReadResult<T> second = tryRead(key, typeRef);
                if (second.hit()) return second.value();
                available = second.available();
            }
            T loaded = loader.get();
            if (!available) return loaded;
            tryWrite(key, loaded, ttl != null ? ttl : DEFAULT_TTL);
            return loaded;
        } finally {
            gate.unlock();
        }
    }

    public void invalidate(String key) {
        if (redisTemplate == null) {
            memoryFallback.remove(key);
            return;
        }
        try {
            redisTemplate.delete(key);
        } catch (Exception ex) {
            log.warn("Não foi possível invalidar cache de catálogo; TTL máximo de 60 segundos.", ex);
        }
    }

    private record ReadResult<T>(boolean hit, T value, boolean available) {}

    private <T> ReadResult<T> tryRead(String key, TypeReference<T> typeRef) {
        if (redisTemplate == null) {
            MemoryEntry entry = memoryFallback.get(key);
            if (entry != null) {
                if (entry.expiresAtNanos() - System.nanoTime() > 0) {
                    try {
                        T val = objectMapper.readValue(entry.json(), typeRef);
                        if (val != null) return new ReadResult<>(true, val, true);
                    } catch (Exception ignored) {
                        memoryFallback.remove(key);
                    }
                } else {
                    memoryFallback.remove(key);
                }
            }
            return new ReadResult<>(false, null, true);
        }
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json != null) {
                T val = objectMapper.readValue(json, typeRef);
                if (val != null) return new ReadResult<>(true, val, true);
            }
            return new ReadResult<>(false, null, true);
        } catch (Exception ex) {
            log.warn("Cache de catálogo indisponível; consultando PostgreSQL: {}", ex.getMessage());
            return new ReadResult<>(false, null, false);
        }
    }

    private <T> void tryWrite(String key, T value, Duration ttl) {
        try {
            String json = objectMapper.writeValueAsString(value);
            if (redisTemplate == null) {
                if (memoryFallback.size() > 2000) {
                    memoryFallback.clear();
                }
                memoryFallback.put(key, new MemoryEntry(json, System.nanoTime() + ttl.toNanos()));
                return;
            }
            redisTemplate.opsForValue().set(key, json, ttl);
        } catch (Exception ex) {
            log.warn("Não foi possível preencher cache de catálogo: {}", ex.getMessage());
        }
    }
}
