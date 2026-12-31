package com.brasil57.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.FilterChain;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class RateLimitingFilterTest {
    private static final String INTERNAL_TOKEN = "internal-verification-token-32-characters";

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisPathExecutesSingleRoundtripForGlobalAndSecondaryLimit() throws Exception {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenReturn(1L);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any()))
                .thenReturn(1L, 0L);

        RateLimitingFilter filter = new RateLimitingFilter(INTERNAL_TOKEN, 1200, redisTemplate);
        FilterChain chain = mock(FilterChain.class);

        // 1. Normal GET -> 1 key (global only)
        MockHttpServletRequest getReq = new MockHttpServletRequest("GET", "/api/v1/products");
        getReq.setRemoteAddr("203.0.113.10");
        MockHttpServletResponse getRes = new MockHttpServletResponse();
        filter.doFilter(getReq, getRes, chain);
        assertThat(getRes.getStatus()).isEqualTo(200);

        ArgumentCaptor<List<String>> singleKeyCaptor = ArgumentCaptor.forClass(List.class);
        verify(redisTemplate).execute(any(RedisScript.class), singleKeyCaptor.capture(), any(), any());
        assertThat(singleKeyCaptor.getValue()).containsExactly("rl:v1:global:external:203.0.113.10");

        // 2. Sensitive POST -> 2 keys (global + account) in a single Redis roundtrip
        MockHttpServletRequest loginReq = new MockHttpServletRequest("POST", "/api/v1/account/login");
        loginReq.setRemoteAddr("203.0.113.10");
        MockHttpServletResponse loginRes1 = new MockHttpServletResponse();
        filter.doFilter(loginReq, loginRes1, chain);
        assertThat(loginRes1.getStatus()).isEqualTo(200);

        MockHttpServletResponse loginRes2 = new MockHttpServletResponse();
        filter.doFilter(loginReq, loginRes2, chain);
        assertThat(loginRes2.getStatus()).isEqualTo(429);

        ArgumentCaptor<List<String>> dualKeyCaptor = ArgumentCaptor.forClass(List.class);
        verify(redisTemplate, times(2)).execute(any(RedisScript.class), dualKeyCaptor.capture(), any(), any(), any());
        assertThat(dualKeyCaptor.getValue())
                .containsExactly("rl:v1:global:external:203.0.113.10", "rl:v1:acct:203.0.113.10");
        verify(chain, times(2)).doFilter(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisFailureFallsBackGracefullyToLocalLruLimiter() throws Exception {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any()))
                .thenThrow(new RedisConnectionFailureException("Redis down"));

        RateLimitingFilter filter = new RateLimitingFilter(INTERNAL_TOKEN, 1200, redisTemplate);
        FilterChain chain = mock(FilterChain.class);

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/account/login");
        req.setRemoteAddr("198.51.100.7");

        for (int i = 0; i < 10; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse blocked = new MockHttpServletResponse();
        filter.doFilter(req, blocked, chain);
        assertThat(blocked.getStatus()).isEqualTo(429);
    }

    @Test
    void localLruDoesNotGloballyClearActiveRateLimitedIpDuringMultiIpFlood() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter(INTERNAL_TOKEN, 1200, null);
        FilterChain chain = mock(FilterChain.class);

        String attackerIp = "192.0.2.99";
        MockHttpServletRequest attackerReq = new MockHttpServletRequest("POST", "/api/v1/account/login");
        attackerReq.setRemoteAddr(attackerIp);

        for (int i = 0; i < 10; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(attackerReq, res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
        }

        // Flood with 20,000 distinct IPs (exceeds total 64 * 256 = 16,384 capacity)
        for (int i = 0; i < 20_000; i++) {
            MockHttpServletRequest floodReq = new MockHttpServletRequest("GET", "/api/v1/products");
            floodReq.setRemoteAddr("10." + ((i >> 16) & 255) + "." + ((i >> 8) & 255) + "." + (i & 255));
            MockHttpServletResponse floodRes = new MockHttpServletResponse();
            filter.doFilter(floodReq, floodRes, chain);
            assertThat(floodRes.getStatus()).isEqualTo(200);
        }

        // Attacker's account bucket was NOT wiped by a global map.clear()
        MockHttpServletResponse stillBlocked = new MockHttpServletResponse();
        filter.doFilter(attackerReq, stillBlocked, chain);
        assertThat(stillBlocked.getStatus()).isEqualTo(429);
    }

    @Test
    void addressWriteLimitPartitionsByAuthenticatedUserId() throws Exception {
        RateLimitingFilter filter = new RateLimitingFilter(INTERNAL_TOKEN, 1200, null);
        FilterChain chain = mock(FilterChain.class);

        AuthenticatedUser user = new AuthenticatedUser(
                UUID.randomUUID(), "cliente@example.com", "stamp", List.of("Customer"), false, false);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));

        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/account/addresses");
        req.setRemoteAddr("203.0.113.50");

        for (int i = 0; i < 30; i++) {
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertThat(res.getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse blocked = new MockHttpServletResponse();
        filter.doFilter(req, blocked, chain);
        assertThat(blocked.getStatus()).isEqualTo(429);
    }
}
