package com.brasil57.infrastructure.security;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Supports BCrypt for newly encoded passwords and transparently verifies
 * legacy ASP.NET Core Identity V2 (PBKDF2-HMAC-SHA1) and V3 (PBKDF2-HMAC-SHA256/512) hashes.
 */
public class AspNetIdentityPasswordEncoder implements PasswordEncoder {
    private final BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder(12);

    @Override
    public String encode(CharSequence rawPassword) {
        return bcrypt.encode(rawPassword);
    }

    @Override
    public boolean matches(CharSequence rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || encodedPassword.isBlank()) {
            return false;
        }
        if (encodedPassword.startsWith("$2a$") || encodedPassword.startsWith("$2b$") || encodedPassword.startsWith("$2y$")) {
            return bcrypt.matches(rawPassword, encodedPassword);
        }
        return verifyAspNetIdentityHash(rawPassword.toString(), encodedPassword);
    }

    @Override
    public boolean upgradeEncoding(String encodedPassword) {
        if (encodedPassword == null) return false;
        return !(encodedPassword.startsWith("$2a$") || encodedPassword.startsWith("$2b$") || encodedPassword.startsWith("$2y$"));
    }

    private boolean verifyAspNetIdentityHash(String password, String encodedHash) {
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(encodedHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        if (decoded.length < 1) return false;
        byte formatMarker = decoded[0];
        if (formatMarker == 0x01) {
            return verifyV3(password, decoded);
        }
        if (formatMarker == 0x00) {
            return verifyV2(password, decoded);
        }
        return false;
    }

    private boolean verifyV2(String password, byte[] decoded) {
        if (decoded.length != 1 + 16 + 32) return false;
        byte[] salt = new byte[16];
        byte[] expectedSubkey = new byte[32];
        System.arraycopy(decoded, 1, salt, 0, 16);
        System.arraycopy(decoded, 17, expectedSubkey, 0, 32);
        byte[] actual = pbkdf2(password, salt, 1000, 32, "PBKDF2WithHmacSHA1");
        return actual != null && MessageDigest.isEqual(actual, expectedSubkey);
    }

    private boolean verifyV3(String password, byte[] decoded) {
        if (decoded.length < 13) return false;
        ByteBuffer buf = ByteBuffer.wrap(decoded).order(ByteOrder.BIG_ENDIAN);
        buf.get(); // 0x01
        int prf = buf.getInt();
        int iterCount = buf.getInt();
        int saltLength = buf.getInt();
        if (saltLength < 16 || iterCount < 1 || decoded.length <= 13 + saltLength) return false;
        String algorithm = switch (prf) {
            case 0 -> "PBKDF2WithHmacSHA1";
            case 1 -> "PBKDF2WithHmacSHA256";
            case 2 -> "PBKDF2WithHmacSHA512";
            default -> null;
        };
        if (algorithm == null) return false;
        byte[] salt = new byte[saltLength];
        buf.get(salt);
        int subkeyLength = decoded.length - 13 - saltLength;
        byte[] expectedSubkey = new byte[subkeyLength];
        buf.get(expectedSubkey);
        byte[] actual = pbkdf2(password, salt, iterCount, subkeyLength, algorithm);
        return actual != null && MessageDigest.isEqual(actual, expectedSubkey);
    }

    private byte[] pbkdf2(String password, byte[] salt, int iterations, int keyBytes, String algorithm) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, keyBytes * 8);
            SecretKeyFactory skf = SecretKeyFactory.getInstance(algorithm);
            return skf.generateSecret(spec).getEncoded();
        } catch (Exception ex) {
            return null;
        }
    }
}
