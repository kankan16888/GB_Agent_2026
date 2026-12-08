// spike/src/test/java/com/cdagent/spike/report/DrillTokenServiceTest.java
package com.cdagent.spike.report;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class DrillTokenServiceTest {

    private final Instant now = Instant.parse("2026-12-08T02:00:00Z");
    private final DrillTokenService service = new DrillTokenService("test-secret-32-bytes-long-000000");

    @Test
    void verifiesMintedTokenAndRejectsTampering() {
        var claims = new DrillTokenService.Claims(
            "tnt_001", "u_001", "art_001", "store", "S001", 1, now.plusSeconds(300));
        String token = service.mint(claims);

        assertEquals("S001", service.verify(token, now).value());

        // 篡改需在解码后的载荷上进行：Base64 串中不含原文子串
        String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8);
        String tampered = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(decoded.replace("S001", "S002").getBytes(StandardCharsets.UTF_8));
        assertThrows(SecurityException.class, () -> service.verify(tampered, now));
    }

    @Test
    void rejectsExpiredToken() {
        var claims = new DrillTokenService.Claims(
            "tnt_001", "u_001", "art_001", "store", "S001", 1, now.minusSeconds(1));
        String token = service.mint(claims);

        assertThrows(SecurityException.class, () -> service.verify(token, now));
    }

    @Test
    void rejectsTokenUsedByAnotherUser() {
        var claims = new DrillTokenService.Claims(
            "tnt_001", "u_001", "art_001", "store", "S001", 1, now.plusSeconds(300));
        String token = service.mint(claims);

        assertThrows(SecurityException.class,
            () -> service.verifyFor(token, "tnt_001", "u_999", now));
    }
}
