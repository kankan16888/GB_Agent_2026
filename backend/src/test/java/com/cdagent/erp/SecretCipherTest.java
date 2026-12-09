package com.cdagent.erp;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SecretCipherTest {

    private static final String KEY = "unit-test-secret-key-0123456789ab";

    @Test
    void encryptsWithRandomIvSoCiphertextDiffers() {
        SecretCipher cipher = new SecretCipher(KEY);

        byte[] first = cipher.encrypt("app-secret-value");
        byte[] second = cipher.encrypt("app-secret-value");

        assertFalse(Arrays.equals(first, second), "同一明文两次加密必须因随机 IV 而不同");
    }

    @Test
    void decryptsRoundTrip() {
        SecretCipher cipher = new SecretCipher(KEY);

        byte[] ciphertext = cipher.encrypt("app-secret-value");

        assertEquals("app-secret-value", cipher.decrypt(ciphertext));
    }

    @Test
    void rejectsTamperedCiphertext() {
        SecretCipher cipher = new SecretCipher(KEY);
        byte[] ciphertext = cipher.encrypt("app-secret-value");
        byte[] tampered = ciphertext.clone();
        tampered[tampered.length - 1] ^= 0x01;

        assertThrows(RuntimeException.class, () -> cipher.decrypt(tampered));
    }

    @Test
    void rejectsShortKey() {
        assertThrows(IllegalArgumentException.class, () -> new SecretCipher("short"));
    }

    @Test
    void ciphertextDoesNotContainPlaintext() {
        SecretCipher cipher = new SecretCipher(KEY);

        byte[] ciphertext = cipher.encrypt("app-secret-value");

        String asText = new String(ciphertext, StandardCharsets.ISO_8859_1);
        assertFalse(asText.contains("app-secret-value"));
        assertEquals(1, ciphertext[0], "密文首字节为格式版本");
    }
}
