package com.brasil57.infrastructure.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.junit.jupiter.api.Test;

class AspNetIdentityPasswordEncoderTest {
    private final AspNetIdentityPasswordEncoder encoder = new AspNetIdentityPasswordEncoder();

    @Test
    void encodesAndMatchesBcryptPasswords() {
        String hash = encoder.encode("StrongPassword1!");
        assertTrue(encoder.matches("StrongPassword1!", hash));
        assertFalse(encoder.matches("WrongPassword1!", hash));
        assertFalse(encoder.upgradeEncoding(hash));
    }

    @Test
    void verifiesLegacyAspNetIdentityV3HashAndFlagsForUpgrade() throws Exception {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        int iterations = 10000;
        PBEKeySpec spec = new PBEKeySpec("StrongPassword1!".toCharArray(), salt, iterations, 32 * 8);
        byte[] subkey = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).getEncoded();

        ByteBuffer buf = ByteBuffer.allocate(13 + salt.length + subkey.length).order(ByteOrder.BIG_ENDIAN);
        buf.put((byte) 0x01);
        buf.putInt(2); // KeyDerivationPrf.HMACSHA512
        buf.putInt(iterations);
        buf.putInt(salt.length);
        buf.put(salt);
        buf.put(subkey);
        String aspNetV3Hash = Base64.getEncoder().encodeToString(buf.array());

        assertTrue(encoder.matches("StrongPassword1!", aspNetV3Hash));
        assertFalse(encoder.matches("WrongPassword1!", aspNetV3Hash));
        assertTrue(encoder.upgradeEncoding(aspNetV3Hash));
    }

    @Test
    void generatesAndVerifiesTotpAndRecoveryCodes() {
        String secret = TotpService.generateSecretKey();
        String code = TotpService.computeCode(secret, java.time.Instant.now().getEpochSecond() / 30L);
        assertTrue(TotpService.verifyCode(secret, code));
        assertFalse(TotpService.verifyCode(secret, "000000".equals(code) ? "111111" : "000000"));
        assertTrue(TotpService.generateRecoveryCodes(8).size() == 8);
    }
}
