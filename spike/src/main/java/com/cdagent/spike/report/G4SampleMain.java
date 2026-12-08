// spike/src/main/java/com/cdagent/spike/report/G4SampleMain.java
package com.cdagent.spike.report;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class G4SampleMain {

    public static void main(String[] args) throws Exception {
        var rows = List.of(
            Map.of("store", "S001", "qty", "2", "amount", "200.00"),
            Map.of("store", "S002", "qty", "3", "amount", "270.00"),
            Map.of("store", "S003", "qty", "1", "amount", "50.00")
        );
        String html = new ReportHtmlRenderer().render(
            "门店周报（样例）", rows, "art_sample_001", Instant.parse("2026-12-08T02:00:00Z"));
        Path out = Path.of("docs/p0/evidence/g4-sample.html");
        Files.createDirectories(out.getParent());
        Files.writeString(out, html, StandardCharsets.UTF_8);
        System.out.println("written: " + out.toAbsolutePath());
    }
}
