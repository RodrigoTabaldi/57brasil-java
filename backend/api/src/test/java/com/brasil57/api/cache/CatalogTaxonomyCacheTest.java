package com.brasil57.api.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CatalogTaxonomyCacheTest {

    private static final TypeReference<String> STRING_TYPE = new TypeReference<>() {};

    @Test
    void memoryFallbackCapsEntriesAtMaxAndRetainsHotKeys() {
        CatalogTaxonomyCache cache = new CatalogTaxonomyCache(null, new ObjectMapper());

        for (int i = 0; i < CatalogTaxonomyCache.MAX_MEMORY_ENTRIES + 120; i++) {
            final int idx = i;
            String val = cache.getOrLoad("key-" + idx, STRING_TYPE, () -> "val-" + idx, Duration.ofSeconds(60));
            assertEquals("val-" + idx, val);
        }

        assertTrue(cache.memoryFallbackSize() <= CatalogTaxonomyCache.MAX_MEMORY_ENTRIES);

        // Most recently inserted entries must remain cached without reloading
        AtomicInteger loads = new AtomicInteger();
        String latest = cache.getOrLoad(
                "key-" + (CatalogTaxonomyCache.MAX_MEMORY_ENTRIES + 119),
                STRING_TYPE,
                () -> {
                    loads.incrementAndGet();
                    return "reloaded";
                },
                Duration.ofSeconds(60));
        assertEquals("val-" + (CatalogTaxonomyCache.MAX_MEMORY_ENTRIES + 119), latest);
        assertEquals(0, loads.get());
    }

    @Test
    void memoryFallbackPurgesExpiredEntriesBeforeEvictingValidOnes() throws InterruptedException {
        CatalogTaxonomyCache cache = new CatalogTaxonomyCache(null, new ObjectMapper());

        for (int i = 0; i < 300; i++) {
            final int idx = i;
            cache.getOrLoad("short-" + idx, STRING_TYPE, () -> "s-" + idx, Duration.ofMillis(10));
        }
        for (int i = 0; i < 200; i++) {
            final int idx = i;
            cache.getOrLoad("long-" + idx, STRING_TYPE, () -> "l-" + idx, Duration.ofSeconds(60));
        }

        Thread.sleep(30);

        // Inserting one more key triggers cleanup of the 300 expired entries without evicting valid long-lived ones
        cache.getOrLoad("trigger", STRING_TYPE, () -> "ok", Duration.ofSeconds(60));
        assertEquals(201, cache.memoryFallbackSize());

        AtomicInteger loads = new AtomicInteger();
        String longVal = cache.getOrLoad("long-0", STRING_TYPE, () -> {
            loads.incrementAndGet();
            return "reloaded";
        }, Duration.ofSeconds(60));
        assertEquals("l-0", longVal);
        assertEquals(0, loads.get());
    }
}
