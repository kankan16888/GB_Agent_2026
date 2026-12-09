package com.cdagent.erp;

import com.cdagent.config.AppProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Objects;

/**
 * ERP app_secret 信封加密：AES-GCM，密文 = [版本(1)][IV(12)][ciphertext+tag]。
 * 密钥只来自环境变量 CDAGENT_ERP_SECRET_KEY，不落库、不进日志。
 */
@Component
public class SecretCipher {

    private static final byte VERSION = 1;
    private static final int MIN_KEY_LENGTH = 32;
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec key;

    @Autowired
    public SecretCipher(AppProperties properties) {
        this(properties.erp() == null ? null : properties.erp().secretKey());
    }

    public SecretCipher(String secretKey) {
        if (secretKey == null || secretKey.length() < MIN_KEY_LENGTH) {
            throw new IllegalArgumentException(
                "ERP secret key must be at least " + MIN_KEY_LENGTH + " characters");
        }
        this.key = new SecretKeySpec(sha256(secretKey), "AES");
    }

    public byte[] encrypt(String plaintext) {
        Objects.requireNonNull(plaintext, "plaintext");
        try {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] payload = new byte[1 + IV_LENGTH + ciphertext.length];
            payload[0] = VERSION;
            System.arraycopy(iv, 0, payload, 1, IV_LENGTH);
            System.arraycopy(ciphertext, 0, payload, 1 + IV_LENGTH, ciphertext.length);
            return payload;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot encrypt secret", e);
        }
    }

    public String decrypt(byte[] payload) {
        if (payload == null || payload.length <= 1 + IV_LENGTH || payload[0] != VERSION) {
            throw new IllegalArgumentException("Unsupported secret ciphertext format");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, payload, 1, IV_LENGTH));
            int length = payload.length - 1 - IV_LENGTH;
            return new String(cipher.doFinal(payload, 1 + IV_LENGTH, length), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("Cannot decrypt secret", e);
        }
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
