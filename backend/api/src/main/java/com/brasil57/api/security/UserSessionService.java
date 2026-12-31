package com.brasil57.api.security;

import com.brasil57.domain.StoreUser;
import com.brasil57.domain.StoreUserToken;
import com.brasil57.infrastructure.repository.StoreUserRepository;
import com.brasil57.infrastructure.repository.StoreUserRoleRepository;
import com.brasil57.infrastructure.repository.StoreUserTokenRepository;
import com.brasil57.infrastructure.security.TotpService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserSessionService {
    public static final String TOKEN_PROVIDER = "[AspNetUserStore]";
    public static final String AUTHENTICATOR_KEY_NAME = "AuthenticatorKey";
    public static final String RECOVERY_CODES_NAME = "RecoveryCodes";
    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final long LOCKOUT_MINUTES = 5;
    private static final long RESET_TOKEN_SECONDS = 3600;

    private final StoreUserRepository userRepository;
    private final StoreUserRoleRepository userRoleRepository;
    private final StoreUserTokenRepository userTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecurityContextRepository securityContextRepository;
    private final SecurityStampCache securityStampCache;
    private final byte[] tokenSecret;

    public UserSessionService(
            StoreUserRepository userRepository,
            StoreUserRoleRepository userRoleRepository,
            StoreUserTokenRepository userTokenRepository,
            PasswordEncoder passwordEncoder,
            SecurityContextRepository securityContextRepository,
            SecurityStampCache securityStampCache,
            @Value("${brasil57.security.token-secret:brasil57-default-dev-token-secret}") String tokenSecret) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.userTokenRepository = userTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityContextRepository = securityContextRepository;
        this.securityStampCache = securityStampCache;
        this.tokenSecret = tokenSecret.getBytes(StandardCharsets.UTF_8);
    }

    public AuthenticatedUser currentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof AuthenticatedUser user) {
            return user;
        }
        return null;
    }

    public UUID currentUserId() {
        AuthenticatedUser p = currentPrincipal();
        return p != null ? p.userId() : null;
    }

    public void signIn(StoreUser user, boolean adminMfa, boolean adminSetup, HttpServletRequest request, HttpServletResponse response) {
        List<String> roles = userRoleRepository.findRoleNamesByUserId(user.getId());
        List<SimpleGrantedAuthority> authorities = roles.stream()
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                .toList();
        AuthenticatedUser principal = new AuthenticatedUser(
                user.getId(),
                user.getEmail(),
                user.getSecurityStamp(),
                List.copyOf(roles),
                adminMfa,
                adminSetup
        );
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(principal, null, authorities);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
        securityStampCache.put(user.getId(), user.getSecurityStamp());
    }

    public void signOut(HttpServletRequest request, HttpServletResponse response) {
        UUID userId = currentUserId();
        if (userId != null) {
            securityStampCache.invalidate(userId);
        }
        SecurityContextHolder.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    public void invalidateSecurityStamp(UUID userId) {
        securityStampCache.invalidate(userId);
    }

    @Transactional
    public boolean checkPasswordWithLockout(StoreUser user, String rawPassword) {
        if (user == null || rawPassword == null) return false;
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (user.isLockoutEnabled() && user.getLockoutEnd() != null && user.getLockoutEnd().isAfter(now)) {
            return false;
        }
        boolean matched = passwordEncoder.matches(rawPassword, user.getPasswordHash());
        if (matched) {
            boolean changed = false;
            if (user.getAccessFailedCount() > 0 || user.getLockoutEnd() != null) {
                user.setAccessFailedCount(0);
                user.setLockoutEnd(null);
                changed = true;
            }
            if (passwordEncoder.upgradeEncoding(user.getPasswordHash())) {
                user.setPasswordHash(passwordEncoder.encode(rawPassword));
                changed = true;
            }
            if (changed) {
                userRepository.saveAndFlush(user);
            }
            return true;
        }
        recordAccessFailed(user);
        return false;
    }

    @Transactional
    public void recordAccessFailed(StoreUser user) {
        if (!user.isLockoutEnabled()) return;
        int next = user.getAccessFailedCount() + 1;
        if (next >= MAX_FAILED_ATTEMPTS) {
            user.setAccessFailedCount(0);
            user.setLockoutEnd(OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(LOCKOUT_MINUTES));
        } else {
            user.setAccessFailedCount(next);
        }
        userRepository.saveAndFlush(user);
    }

    @Transactional
    public void resetAccessFailedCount(StoreUser user) {
        user.setAccessFailedCount(0);
        user.setLockoutEnd(null);
        userRepository.saveAndFlush(user);
    }

    public String getAuthenticatorKey(UUID userId) {
        return userTokenRepository.findByUserIdAndLoginProviderAndName(userId, TOKEN_PROVIDER, AUTHENTICATOR_KEY_NAME)
                .map(StoreUserToken::getValue)
                .orElse(null);
    }

    @Transactional
    public String ensureAuthenticatorKey(UUID userId) {
        String existing = getAuthenticatorKey(userId);
        if (existing != null && !existing.isBlank()) {
            return existing;
        }
        String key = TotpService.generateSecretKey();
        userTokenRepository.saveAndFlush(new StoreUserToken(userId, TOKEN_PROVIDER, AUTHENTICATOR_KEY_NAME, key));
        return key;
    }

    @Transactional
    public List<String> generateNewRecoveryCodes(UUID userId, int count) {
        List<String> codes = TotpService.generateRecoveryCodes(count);
        String joined = String.join(";", codes);
        userTokenRepository.saveAndFlush(new StoreUserToken(userId, TOKEN_PROVIDER, RECOVERY_CODES_NAME, joined));
        return codes;
    }

    @Transactional
    public boolean redeemRecoveryCode(UUID userId, String code) {
        if (code == null || code.isBlank()) return false;
        StoreUserToken token = userTokenRepository.findByUserIdAndLoginProviderAndName(userId, TOKEN_PROVIDER, RECOVERY_CODES_NAME)
                .orElse(null);
        if (token == null || token.getValue() == null || token.getValue().isBlank()) return false;
        List<String> codes = new ArrayList<>(Arrays.asList(token.getValue().split(";")));
        String trimmed = code.trim();
        if (!codes.remove(trimmed)) {
            return false;
        }
        token.setValue(String.join(";", codes));
        userTokenRepository.saveAndFlush(token);
        return true;
    }

    public String generatePasswordResetToken(StoreUser user) {
        long expiresAt = Instant.now().getEpochSecond() + RESET_TOKEN_SECONDS;
        String payload = user.getId() + "|" + expiresAt;
        String sig = signResetPayload(payload, user.getSecurityStamp());
        String full = payload + "|" + sig;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(full.getBytes(StandardCharsets.UTF_8));
    }

    public boolean verifyPasswordResetToken(StoreUser user, String token) {
        if (user == null || token == null || token.isBlank()) return false;
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
            String[] parts = decoded.split("\\|");
            if (parts.length != 3) return false;
            if (!user.getId().toString().equals(parts[0])) return false;
            long expiresAt = Long.parseLong(parts[1]);
            if (Instant.now().getEpochSecond() > expiresAt) return false;
            String expectedSig = signResetPayload(parts[0] + "|" + parts[1], user.getSecurityStamp());
            return MessageDigest.isEqual(
                    expectedSig.getBytes(StandardCharsets.UTF_8),
                    parts[2].getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception ex) {
            return false;
        }
    }

    private String signResetPayload(String payload, String securityStamp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(tokenSecret, "HmacSHA256"));
            byte[] digest = mac.doFinal((payload + "|" + (securityStamp == null ? "" : securityStamp)).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
