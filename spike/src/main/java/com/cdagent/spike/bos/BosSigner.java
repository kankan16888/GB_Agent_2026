// spike/src/main/java/com/cdagent/spike/bos/BosSigner.java
package com.cdagent.spike.bos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class BosSigner {

    private static final DateTimeFormatter TS =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private BosSigner() {}

    public static String sign(String appkey, String timestamp, String appSecret) {
        try {
            var digest = MessageDigest.getInstance("MD5")
                .digest((appkey + timestamp + appSecret).getBytes(StandardCharsets.UTF_8));
            var hex = new StringBuilder(32);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 unavailable", e);
        }
    }

    public static String timestamp(Instant now, ZoneId zone) {
        return TS.format(now.atZone(zone));
    }
}
