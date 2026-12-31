package com.brasil57.api.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.brasil57.api.security.AuthenticatedUser;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;

class AppInfraConfigTest {

    @Test
    void sessionRedisSerializerRoundTripsSecurityContextWithAuthenticatedUser() {
        RedisSerializer<Object> serializer = AppInfraConfig.sessionRedisSerializer();
        AuthenticatedUser principal = new AuthenticatedUser(
                UUID.randomUUID(),
                "cliente@example.test",
                "stamp-123",
                List.of("Customer"),
                false,
                false
        );
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                principal,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_Customer"))
        );
        SecurityContextImpl context = new SecurityContextImpl(auth);

        byte[] bytes = serializer.serialize(context);
        assertNotNull(bytes);

        Object restored = serializer.deserialize(bytes);
        SecurityContext restoredCtx = assertInstanceOf(SecurityContext.class, restored);
        AuthenticatedUser restoredUser = assertInstanceOf(AuthenticatedUser.class, restoredCtx.getAuthentication().getPrincipal());
        assertEquals(principal.userId(), restoredUser.userId());
        assertEquals(principal.email(), restoredUser.email());
        assertEquals(principal.securityStamp(), restoredUser.securityStamp());
        assertTrue(restoredUser.hasRole("Customer"));
    }
}
