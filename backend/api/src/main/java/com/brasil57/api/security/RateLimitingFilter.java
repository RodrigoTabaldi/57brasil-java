package com.brasil57.api.security;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RateLimitingFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(RateLimitingFilter.class);

    private static final String REDIS_KEY_PREFIX = "rl:v1:";
    private static final String WINDOW_MILLIS_ARG = "60000";
    private static final long REDIS_WARN_INTERVAL_NANOS = Duration.ofSeconds(30).toNanos();

    /**
     * Atomic single-roundtrip Redis rate-limit script.
     * Checks global limit (KEYS[1], ARGV[1]) and, when provided, endpoint limit (KEYS[2], ARGV[3])
     * within a fixed window of ARGV[2] ms. Returns 1 if allowed, 0 if rate-limited.
     */
    private static final DefaultRedisScript<Long> RATE_LIMIT_SCRIPT;
    static {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setResultType(Long.class);
        script.setScriptText("""
                local g = redis.call('INCR', KEYS[1])
                if g == 1 or redis.call('PTTL', KEYS[1]) == -1 then
                    redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[2]))
                end
                if g > tonumber(ARGV[1]) then
                    return 0
                end
                if #KEYS > 1 then
                    local s = redis.call('INCR', KEYS[2])
                    if s == 1 or redis.call('PTTL', KEYS[2]) == -1 then
                        redis.call('PEXPIRE', KEYS[2], tonumber(ARGV[2]))
                    end
                    if s > tonumber(ARGV[3]) then
                        return 0
                    end
                end
                return 1
                """);
        RATE_LIMIT_SCRIPT = script;
    }

    private final byte[] internalTokenBytes;
    private final int internalPermitLimit;
    private final @Nullable StringRedisTemplate redisTemplate;
    private final AtomicLong lastRedisWarnNanos = new AtomicLong(0L);

    private final LocalBucketStore globalBuckets = new LocalBucketStore();
    private final LocalBucketStore accountBuckets = new LocalBucketStore();
    private final LocalBucketStore addressBuckets = new LocalBucketStore();

    public RateLimitingFilter(
            String internalToken,
            int internalPermitLimit) {
        this(internalToken, internalPermitLimit, null);
    }

    @Autowired
    public RateLimitingFilter(
            @Value("${brasil57.internal-requests.token:}") String internalToken,
            @Value("${brasil57.internal-requests.permit-limit:1200}") int internalPermitLimit,
            @Nullable StringRedisTemplate redisTemplate) {
        this.internalTokenBytes = (internalToken == null || internalToken.isBlank())
                ? new byte[0]
                : internalToken.getBytes(StandardCharsets.UTF_8);
        this.internalPermitLimit = Math.clamp(internalPermitLimit, 120, 120_000);
        this.redisTemplate = redisTemplate;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String remoteIp = request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";

        // 1. Global limiter partition
        String suppliedHeader = request.getHeader("X-Brasil57-Internal");
        byte[] supplied = suppliedHeader != null ? suppliedHeader.getBytes(StandardCharsets.UTF_8) : new byte[0];
        boolean isInternal = internalTokenBytes.length >= 32
                && supplied.length == internalTokenBytes.length
                && MessageDigest.isEqual(supplied, internalTokenBytes);

        String globalPartition = isInternal ? "internal" : "external:" + remoteIp;
        int globalLimit = isInternal ? internalPermitLimit : 120;

        // 2. Endpoint-specific limiter partition (if applicable)
        String path = request.getRequestURI();
        String method = request.getMethod();
        LocalBucketStore secondaryStore = null;
        String secondaryPrefix = null;
        String secondaryPartition = null;
        int secondaryLimit = 0;

        if (isAccountLimited(path, method)) {
            secondaryStore = accountBuckets;
            secondaryPrefix = "acct:";
            secondaryPartition = remoteIp;
            secondaryLimit = 10;
        } else if (isAddressWriteLimited(path, method)) {
            String key = remoteIp;
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
                key = user.userId().toString();
            }
            secondaryStore = addressBuckets;
            secondaryPrefix = "addr:";
            secondaryPartition = key;
            secondaryLimit = 30;
        }

        if (!tryConsume(globalPartition, globalLimit, secondaryStore, secondaryPrefix, secondaryPartition, secondaryLimit)) {
            response.setStatus(429);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean tryConsume(
            String globalPartition,
            int globalLimit,
            @Nullable LocalBucketStore secondaryStore,
            @Nullable String secondaryPrefix,
            @Nullable String secondaryPartition,
            int secondaryLimit) {
        if (redisTemplate != null) {
            try {
                String globalKey = REDIS_KEY_PREFIX + "global:" + globalPartition;
                Long allowed;
                if (secondaryPartition != null) {
                    String secondaryKey = REDIS_KEY_PREFIX + secondaryPrefix + secondaryPartition;
                    allowed = redisTemplate.execute(
                            RATE_LIMIT_SCRIPT,
                            List.of(globalKey, secondaryKey),
                            Integer.toString(globalLimit),
                            WINDOW_MILLIS_ARG,
                            Integer.toString(secondaryLimit));
                } else {
                    allowed = redisTemplate.execute(
                            RATE_LIMIT_SCRIPT,
                            List.of(globalKey),
                            Integer.toString(globalLimit),
                            WINDOW_MILLIS_ARG);
                }
                if (allowed != null) {
                    return allowed == 1L;
                }
            } catch (Exception ex) {
                logRedisFallbackThrottled(ex);
            }
        }

        if (!globalBuckets.tryConsume(globalPartition, globalLimit)) {
            return false;
        }
        if (secondaryStore != null && secondaryPartition != null) {
            return secondaryStore.tryConsume(secondaryPartition, secondaryLimit);
        }
        return true;
    }

    private void logRedisFallbackThrottled(Exception ex) {
        long now = System.nanoTime();
        long prev = lastRedisWarnNanos.get();
        if (now - prev >= REDIS_WARN_INTERVAL_NANOS && lastRedisWarnNanos.compareAndSet(prev, now)) {
            log.warn("Redis indisponível para rate limiting; usando fallback local LRU: {}", ex.getMessage());
        }
    }

    private static boolean isAccountLimited(String path, String method) {
        if (path == null || !"POST".equalsIgnoreCase(method)) return false;
        return path.equals("/api/v1/account/register")
                || path.equals("/api/v1/account/login")
                || path.equals("/api/v1/account/forgot-password")
                || path.equals("/api/v1/account/reset-password")
                || path.equals("/api/v1/admin/session")
                || path.equals("/api/v1/admin/mfa/setup")
                || path.equals("/api/v1/checkout/quote")
                || path.equals("/api/v1/orders")
                || (path.startsWith("/api/v1/products/") && (path.endsWith("/shipping-quote") || path.endsWith("/purchase-requests")))
                || (path.startsWith("/api/v1/part-types/") && path.endsWith("/purchase-requests"));
    }

    private static boolean isAddressWriteLimited(String path, String method) {
        if (path == null || !path.startsWith("/api/v1/account/addresses")) return false;
        return "POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method);
    }

    public void resetForTests() {
        globalBuckets.clear();
        accountBuckets.clear();
        addressBuckets.clear();
        if (redisTemplate != null) {
            try {
                Set<String> keys = redisTemplate.keys(REDIS_KEY_PREFIX + "*");
                if (keys != null && !keys.isEmpty()) {
                    redisTemplate.delete(keys);
                }
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Striped access-order LRU bucket store for local fallback when Redis is unconfigured or unavailable.
     * Uses ReentrantLock per stripe to avoid virtual-thread pinning and evicts only the eldest entry
     * in the affected stripe rather than clearing all counters globally.
     */
    private static final class LocalBucketStore {
        private static final int STRIPE_COUNT = 64;
        private static final int MAX_ENTRIES_PER_STRIPE = 256;

        private final ReentrantLock[] locks = new ReentrantLock[STRIPE_COUNT];
        private final LinkedHashMap<String, Bucket>[] maps;

        @SuppressWarnings("unchecked")
        LocalBucketStore() {
            this.maps = new LinkedHashMap[STRIPE_COUNT];
            for (int i = 0; i < STRIPE_COUNT; i++) {
                locks[i] = new ReentrantLock();
                maps[i] = new LinkedHashMap<>(64, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) {
                        return size() > MAX_ENTRIES_PER_STRIPE;
                    }
                };
            }
        }

        boolean tryConsume(String key, int limitPerMinute) {
            int stripe = stripeIndex(key);
            ReentrantLock lock = locks[stripe];
            lock.lock();
            try {
                LinkedHashMap<String, Bucket> map = maps[stripe];
                Bucket bucket = map.get(key);
                if (bucket == null) {
                    bucket = Bucket.builder()
                            .addLimit(Bandwidth.builder()
                                    .capacity(limitPerMinute)
                                    .refillIntervally(limitPerMinute, Duration.ofMinutes(1))
                                    .build())
                            .build();
                    map.put(key, bucket);
                }
                return bucket.tryConsume(1);
            } finally {
                lock.unlock();
            }
        }

        void clear() {
            for (int i = 0; i < STRIPE_COUNT; i++) {
                locks[i].lock();
                try {
                    maps[i].clear();
                } finally {
                    locks[i].unlock();
                }
            }
        }

        private static int stripeIndex(String key) {
            int h = key.hashCode();
            h ^= (h >>> 16);
            return h & (STRIPE_COUNT - 1);
        }
    }
}
