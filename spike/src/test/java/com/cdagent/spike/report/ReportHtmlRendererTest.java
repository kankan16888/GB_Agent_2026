// spike/src/test/java/com/cdagent/spike/report/ReportHtmlRendererTest.java
package com.cdagent.spike.report;

import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReportHtmlRendererTest {

    @Test
    void rendersSelfContainedDrillableHtmlAndEscapesInjection() {
        var rows = List.of(
            Map.of("store", "S001", "qty", "2", "amount", "200.00"),
            Map.<String, String>of("store", "</script><img src=x onerror=alert(1)>", "qty", "1", "amount", "100.00")
        );

        String html = new ReportHtmlRenderer().render("门店周报", rows, "art_001", Instant.parse("2026-12-08T02:00:00Z"));

        var doc = Jsoup.parse(html);
        assertEquals(2, doc.select("[data-drill]").size());
        assertTrue(doc.select("script").toString().contains("<\\/script>"));
        assertFalse(html.contains("</script><img"));
        assertTrue(doc.select("[src^=http], [href^=http]").isEmpty());
        assertTrue(html.contains("default-src 'none'"));
    }
}
