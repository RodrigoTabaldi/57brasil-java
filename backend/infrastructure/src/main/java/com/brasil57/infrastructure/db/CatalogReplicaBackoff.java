package com.brasil57.infrastructure.db;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.stereotype.Component;

@Component
public class CatalogReplicaBackoff {
    private final AtomicLong retryAfterNanos = new AtomicLong(0);
    private final AtomicLong healthyUntilNanos = new AtomicLong(0);
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);

    public boolean canAttempt() {
        return System.nanoTime() - retryAfterNanos.get() >= 0;
    }

    public boolean isRecentlyHealthy() {
        return healthyUntilNanos.get() - System.nanoTime() > 0;
    }

    public void markHealthy() {
        consecutiveFailures.set(0);
        healthyUntilNanos.set(System.nanoTime() + 5_000_000_000L);
    }

    public void markUnavailable() {
        healthyUntilNanos.set(0);
        int failures = consecutiveFailures.incrementAndGet();
        long delayMs = switch (failures) {
            case 1 -> 5_000L;
            case 2 -> 15_000L;
            case 3 -> 30_000L;
            default -> 60_000L;
        };
        retryAfterNanos.set(System.nanoTime() + delayMs * 1_000_000L);
    }
}
