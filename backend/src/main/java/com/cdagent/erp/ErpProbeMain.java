package com.cdagent.erp;

import com.cdagent.erp.bos.BosConnector;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 真实 Bos 环境探针：只从环境变量读取凭据，缺一即 BLOCKED 并非 0 退出。
 * 输出不得包含 appSecret 或完整签名。
 */
public final class ErpProbeMain {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private ErpProbeMain() {
    }

    public static void main(String[] args) throws Exception {
        String baseUrl = env("BOS_BASE_URL");
        String appkey = env("BOS_APPKEY");
        String appSecret = env("BOS_APPSECRET");

        List<String> missing = new ArrayList<>();
        if (baseUrl == null) {
            missing.add("BOS_BASE_URL");
        }
        if (appkey == null) {
            missing.add("BOS_APPKEY");
        }
        if (appSecret == null) {
            missing.add("BOS_APPSECRET");
        }
        if (!missing.isEmpty()) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "BLOCKED");
            result.put("error", "missing " + String.join("/", missing));
            print(result);
            System.exit(2);
        }

        String envelope = envOrDefault("BOS_ENVELOPE", "v08");
        try {
            String host = URI.create(baseUrl).getHost();
            if (host == null) {
                throw new IllegalStateException("BOS_BASE_URL 缺少主机名");
            }
            BosConnector connector = new BosConnector(baseUrl, appkey, appSecret, envelope, 100,
                Duration.ofSeconds(60), 60, List.of(host));

            BosConnector.BosPing ping = connector.ping();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", ping.ok() ? "OK" : "FAILED");
            result.put("envelope", envelope);
            result.put("latencyMs", ping.latencyMs());
            result.put("version", ping.version());
            print(result);
            System.exit(ping.ok() ? 0 : 1);
        } catch (RuntimeException e) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("status", "FAILED");
            result.put("envelope", envelope);
            result.put("error", sanitize(e.getMessage()));
            print(result);
            System.exit(1);
        }
    }

    private static void print(Map<String, Object> result) throws Exception {
        System.out.println(MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(result));
    }

    private static String sanitize(String message) {
        if (message == null) {
            return "";
        }
        String cleaned = message.replaceAll("[\\r\\n\\t]", " ").trim();
        return cleaned.length() > 300 ? cleaned.substring(0, 300) + "..." : cleaned;
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? null : value;
    }

    private static String envOrDefault(String name, String fallback) {
        String value = env(name);
        return value == null ? fallback : value;
    }
}
