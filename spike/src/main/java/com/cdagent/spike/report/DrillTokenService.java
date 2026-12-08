// spike/src/main/java/com/cdagent/spike/report/DrillTokenService.java
package com.cdagent.spike.report;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

public final class DrillTokenService {

    public record Claims(String tenantId, String userId, String artifactId,
                         String dimension, String value, int level, Instant expiresAt) {}

    private final byte[] secret;

    public DrillTokenService(String secret) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String mint(Claims claims) {
        String payload = String.join("|", claims.tenantId(), claims.userId(), claims.artifactId(),
            claims.dimension(), claims.value(), String.valueOf(claims.level()),
            String.valueOf(claims.expiresAt().getEpochSecond()));
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString((payload + "|" + hmac(payload)).getBytes(StandardCharsets.UTF_8));
    }

    public Claims verify(String token, Instant now) {
        String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
        int last = decoded.lastIndexOf('|');
        if (last < 0) {
            throw new SecurityException("malformed token");
        }
        String payload = decoded.substring(0, last);
        String signature = decoded.substring(last + 1);
        if (!hmac(payload).equals(signature)) {
            throw new SecurityException("bad signature");
        }
        String[] parts = payload.split("\\|");
        if (parts.length != 7) {
            throw new SecurityException("malformed claims");
        }
        Instant expiresAt = Instant.ofEpochSecond(Long.parseLong(parts[6]));
        if (!now.isBefore(expiresAt)) {
            throw new SecurityException("expired token");
        }
        return new Claims(parts[0], parts[1], parts[2], parts[3], parts[4],
            Integer.parseInt(parts[5]), expiresAt);
    }

    public Claims verifyFor(String token, String tenantId, String userId, Instant now) {
        Claims claims = verify(token, now);
        if (!claims.tenantId().equals(tenantId) || !claims.userId().equals(userId)) {
            throw new SecurityException("scope mismatch");
        }
        return claims;
    }

    private String hmac(String payload) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            var bytes = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder();
            for (byte b : bytes) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
