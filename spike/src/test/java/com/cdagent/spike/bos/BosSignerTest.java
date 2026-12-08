// spike/src/test/java/com/cdagent/spike/bos/BosSignerTest.java
package com.cdagent.spike.bos;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BosSignerTest {

    @Test
    void signsWithMd5Lowercase() {
        // appkey=demo-appkey, timestamp=2026-12-08 10:00:00.000, appSecret=md5("123456")
        assertEquals(
            "0cf9ea43c158e23d826687fbc789a91d",
            BosSigner.sign("demo-appkey", "2026-12-08 10:00:00.000", "e10adc3949ba59abbe56e057f20f883e")
        );
    }

    @Test
    void formatsTimestampWithMillisInShanghai() {
        Instant fixed = Instant.parse("2026-12-08T02:00:00Z");
        assertEquals("2026-12-08 10:00:00.000", BosSigner.timestamp(fixed, ZoneId.of("Asia/Shanghai")));
    }

    @Test
    void buildsBothEnvelopeShapes() throws Exception {
        var params = Map.<String, Object>of("table", "C_ORDER", "range", 1);
        var mapper = new ObjectMapper();

        var v08 = mapper.writeValueAsString(BosEnvelope.v08("Query", params));
        var v2 = mapper.writeValueAsString(BosEnvelope.v2("Query", params));

        assertTrue(v08.contains("\"transactions\""));
        assertTrue(v08.contains("\"command\":\"Query\""));
        assertTrue(v2.startsWith("["));
        assertTrue(v2.contains("\"command\":\"Query\""));
    }
}
