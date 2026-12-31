package com.brasil57.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.brasil57.infrastructure.repository.StoreUserRepository;
import jakarta.servlet.FilterChain;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class SecurityStampCacheTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisHitSkipsDatabaseQuery() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        StoreUserRepository repo = mock(StoreUserRepository.class);
        UUID userId = UUID.randomUUID();

        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(SecurityStampCache.cacheKey(userId))).thenReturn("stamp-1");

        SecurityStampCache cache = new SecurityStampCache(redis, repo, 20);
        assertEquals("stamp-1", cache.getSecurityStamp(userId));
        verify(repo, never()).findSecurityStampById(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisMissLoadsFromDatabaseAndCachesWithTtl() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        StoreUserRepository repo = mock(StoreUserRepository.class);
        UUID userId = UUID.randomUUID();

        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(SecurityStampCache.cacheKey(userId))).thenReturn(null);
        when(repo.findSecurityStampById(userId)).thenReturn(Optional.of("stamp-db"));

        SecurityStampCache cache = new SecurityStampCache(redis, repo, 20);
        assertEquals("stamp-db", cache.getSecurityStamp(userId));
        verify(repo, times(1)).findSecurityStampById(userId);
        verify(ops).set(SecurityStampCache.cacheKey(userId), "stamp-db", Duration.ofSeconds(20));
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFailureFallsBackGracefullyToDatabase() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        StoreUserRepository repo = mock(StoreUserRepository.class);
        UUID userId = UUID.randomUUID();

        when(redis.opsForValue()).thenReturn(ops);
        when(ops.get(SecurityStampCache.cacheKey(userId)))
                .thenThrow(new RedisConnectionFailureException("Redis down"));
        when(repo.findSecurityStampById(userId)).thenReturn(Optional.of("stamp-db"));

        SecurityStampCache cache = new SecurityStampCache(redis, repo, 20);
        assertEquals("stamp-db", cache.getSecurityStamp(userId));
        verify(repo, times(1)).findSecurityStampById(userId);
        verify(ops, never()).set(any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidateDeletesRedisKeyAndHandlesFailureGracefully() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        StoreUserRepository repo = mock(StoreUserRepository.class);
        UUID userId = UUID.randomUUID();

        SecurityStampCache cache = new SecurityStampCache(redis, repo, 20);
        cache.invalidate(userId);
        verify(redis).delete(SecurityStampCache.cacheKey(userId));

        doThrow(new RedisConnectionFailureException("Redis down"))
                .when(redis).delete(eq(SecurityStampCache.cacheKey(userId)));
        cache.invalidate(userId);
    }

    @Test
    void memoryFallbackCachesAndInvalidatesWhenRedisIsAbsent() {
        StoreUserRepository repo = mock(StoreUserRepository.class);
        UUID userId = UUID.randomUUID();
        when(repo.findSecurityStampById(userId)).thenReturn(Optional.of("s1"), Optional.of("s2"));

        SecurityStampCache cache = new SecurityStampCache(null, repo, 20);
        assertEquals("s1", cache.getSecurityStamp(userId));
        assertEquals("s1", cache.getSecurityStamp(userId));
        verify(repo, times(1)).findSecurityStampById(userId);

        cache.invalidate(userId);
        assertEquals("s2", cache.getSecurityStamp(userId));
        verify(repo, times(2)).findSecurityStampById(userId);
    }

    @Test
    void filterInvalidatesSessionOnMismatchAndKeepsOnMatch() throws Exception {
        SecurityStampCache cache = mock(SecurityStampCache.class);
        SecurityStampValidationFilter filter = new SecurityStampValidationFilter(cache);
        UUID userId = UUID.randomUUID();
        AuthenticatedUser principal = new AuthenticatedUser(userId, "user@example.com", "stamp-1", List.of("Customer"), false, false);

        when(cache.getSecurityStamp(userId)).thenReturn("stamp-1");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
        MockHttpServletRequest req1 = new MockHttpServletRequest();
        req1.getSession(true);
        filter.doFilterInternal(req1, new MockHttpServletResponse(), mock(FilterChain.class));
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());

        when(cache.getSecurityStamp(userId)).thenReturn("stamp-2");
        MockHttpServletRequest req2 = new MockHttpServletRequest();
        req2.getSession(true);
        filter.doFilterInternal(req2, new MockHttpServletResponse(), mock(FilterChain.class));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
