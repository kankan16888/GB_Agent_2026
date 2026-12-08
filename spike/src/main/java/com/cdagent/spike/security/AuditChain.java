// spike/src/main/java/com/cdagent/spike/security/AuditChain.java
package com.cdagent.spike.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

public final class AuditChain {

    public record Entry(String prevHash, String payload, String hash) {}

    private String prevHash = "GENESIS";

    public Entry append(String canonicalJson) {
        String hash = sha256(prevHash + canonicalJson);
        var entry = new Entry(prevHash, canonicalJson, hash);
        prevHash = hash;
        return entry;
    }

    public static boolean verify(List<Entry> entries) {
        String expectedPrev = "GENESIS";
        for (Entry entry : entries) {
            if (!expectedPrev.equals(entry.prevHash())) {
                return false;
            }
            if (!sha256(entry.prevHash() + entry.payload()).equals(entry.hash())) {
                return false;
            }
            expectedPrev = entry.hash();
        }
        return true;
    }

    private static String sha256(String value) {
        try {
            var bytes = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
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
