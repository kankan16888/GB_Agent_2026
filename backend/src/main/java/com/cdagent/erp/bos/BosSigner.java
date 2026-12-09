package com.cdagent.erp.bos;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Bos 签名：sip_sign = md5(appkey + timestamp + appSecret)，32 位小写。
 */
public final class BosSigner {

    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIMESTAMP =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    private BosSigner() {
    }

    public static String sign(String appkey, String timestamp, String appSecret) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5")
                .digest((appkey + timestamp + appSecret).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(32);
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 unavailable", e);
        }
    }

    public static String timestamp(Instant now) {
        return TIMESTAMP.format(now.atZone(SHANGHAI));
    }
}
