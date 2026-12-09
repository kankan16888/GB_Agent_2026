package com.cdagent.erp.bos;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BosSignerTest {

    @Test
    void signsAppkeyTimestampSecretWithLowercaseMd5() {
        // appkey=demo-appkey, timestamp=2026-12-08 10:00:00.000, appSecret=md5("123456")
        assertEquals(
            "0cf9ea43c158e23d826687fbc789a91d",
            BosSigner.sign("demo-appkey", "2026-12-08 10:00:00.000", "e10adc3949ba59abbe56e057f20f883e"));
    }

    @Test
    void formatsTimestampWithMillisInShanghai() {
        Instant fixed = Instant.parse("2026-12-08T02:00:00Z");
        assertEquals("2026-12-08 10:00:00.000", BosSigner.timestamp(fixed));
    }
}
