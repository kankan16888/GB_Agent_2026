// spike/src/main/java/com/cdagent/spike/bos/BosProbeMain.java
package com.cdagent.spike.bos;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BosProbeMain {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        String base = env("BOS_BASE_URL");
        String appkey = env("BOS_APPKEY");
        String secret = env("BOS_APPSECRET");
        if (base == null || appkey == null || secret == null) {
            write(Map.of("status", "BLOCKED", "error", "missing BOS_BASE_URL/BOS_APPKEY/BOS_APPSECRET"));
            System.exit(2);
        }

        String envelope = envOrDefault("BOS_ENVELOPE", "v08");
        String table = envOrDefault("BOS_TABLE", "C_ORDER");
        List<String> columns = List.of(envOrDefault("BOS_COLUMNS", "ID,AK").split(","));
        String ts = BosSigner.timestamp(Instant.now(), ZoneId.of("Asia/Shanghai"));
        String sign = BosSigner.sign(appkey, ts, secret);

        Map<String, Object> params = Map.of("table", table, "columns", columns, "start", 0, "range", 1);
        Object body = "v08".equals(envelope) ? BosEnvelope.v08("Query", params) : BosEnvelope.v2("Query", params);

        long begin = System.currentTimeMillis();
        var request = HttpRequest.newBuilder(URI.create(base + "?sip_appkey=" + appkey
                + "&sip_timestamp=" + java.net.URLEncoder.encode(ts, java.nio.charset.StandardCharsets.UTF_8)
                + "&sip_sign=" + sign))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json; charset=utf-8")
            .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body)))
            .build();

        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        long latency = System.currentTimeMillis() - begin;

        String sip = response.headers().firstValue("sip_status").orElse("");
        boolean ok = response.statusCode() / 100 == 2 && ("9999".equals(sip) || sip.isEmpty());
        var result = new LinkedHashMap<String, Object>();
        result.put("status", ok ? "OK" : "FAILED");
        result.put("httpStatus", response.statusCode());
        result.put("sipStatus", sip);
        result.put("latencyMs", latency);
        result.put("envelope", envelope);
        result.put("table", table);
        result.put("rows", countRows(response.body()));
        result.put("error", ok ? "" : truncate(response.body()));
        write(result);
        System.exit("OK".equals(result.get("status")) ? 0 : 1);
    }

    private static int countRows(String body) {
        try {
            var node = MAPPER.readTree(body);
            var rows = node.isArray() && node.size() > 0 ? node.get(0).get("rows") : null;
            return rows != null && rows.isArray() ? rows.size() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String truncate(String value) {
        return value == null ? "" : value.substring(0, Math.min(300, value.length()));
    }

    private static String env(String name) {
        var value = System.getenv(name);
        return value == null || value.isBlank() ? null : value;
    }

    private static String envOrDefault(String name, String fallback) {
        var value = env(name);
        return value == null ? fallback : value;
    }

    private static void write(Map<String, Object> result) throws Exception {
        Path path = Path.of("docs/p0/evidence/g1-real.json");
        Files.createDirectories(path.getParent());
        Files.writeString(path, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result));
        System.out.println(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result));
    }
}
