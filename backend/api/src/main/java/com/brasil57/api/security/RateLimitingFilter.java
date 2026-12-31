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
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RateLimitingFilter extends OncePerRequestFilter {
    private final byte[] internalTokenBytes;
    private final int internalPermitLimit;
    private final ConcurrentHashMap<String, Bucket> globalBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Bucket> accountBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Bucket> addressBuckets = new ConcurrentHashMap<>();

    public RateLimitingFilter(
            @Value("${brasil57.internal-requests.token:}") String internalToken,
            @Value("${brasil57.internal-requests.permit-limit:1200}") int internalPermitLimit) {
        this.internalTokenBytes = (internalToken == null || internalToken.isBlank())
                ? new byte[0]
                : internalToken.getBytes(StandardCharsets.UTF_8);
        this.internalPermitLimit = Math.clamp(internalPermitLimit, 120, 120_000);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String remoteIp = request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";

        // 1. Global limiter
        String suppliedHeader = request.getHeader("X-Brasil57-Internal");
        byte[] supplied = suppliedHeader != null ? suppliedHeader.getBytes(StandardCharsets.UTF_8) : new byte[0];
        boolean isInternal = internalTokenBytes.length >= 32
                && supplied.length == internalTokenBytes.length
                && MessageDigest.isEqual(supplied, internalTokenBytes);

        String globalPartition = isInternal ? "internal" : "external:" + remoteIp;
        int globalLimit = isInternal ? internalPermitLimit : 120;
        Bucket globalBucket = getOrCreate(globalBuckets, globalPartition, globalLimit);
        if (!globalBucket.tryConsume(1)) {
            response.setStatus(429);
            return;
        }

        // 2. Endpoint-specific limiters
        String path = request.getRequestURI();
        String method = request.getMethod();
        if (isAccountLimited(path, method)) {
            Bucket bucket = getOrCreate(accountBuckets, remoteIp, 10);
            if (!bucket.tryConsume(1)) {
                response.setStatus(429);
                return;
            }
        } else if (isAddressWriteLimited(path, method)) {
            String key = remoteIp;
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
                key = user.userId().toString();
            }
            Bucket bucket = getOrCreate(addressBuckets, key, 30);
            if (!bucket.tryConsume(1)) {
                response.setStatus(429);
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private static Bucket getOrCreate(ConcurrentHashMap<String, Bucket> map, String key, int limitPerMinute) {
        if (map.size() > 10_000) {
            map.clear();
        }
        return map.computeIfAbsent(key, k -> Bucket.builder()
                .addLimit(Bandwidth.builder()
                        .capacity(limitPerMinute)
                        .refillIntervally(limitPerMinute, Duration.ofMinutes(1))
                        .build())
                .build());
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
    }
}
