package com.cdagent.erp.bos;

import com.cdagent.guard.PartialResult;
import com.cdagent.guard.QueryLimits;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Bos 连接器：签名、信封、分页拉全、超时与有限重试、错误归一、本地限流与 SSRF 白名单。
 * 日志与异常消息不得出现 appSecret 或完整签名。
 */
public final class BosConnector {

    private static final int MAX_RETRIES = 2;
    private static final long RETRY_BACKOFF_MS = 100;
    private static final int MAX_PAGES = 10_000;
    // 真实环境已确认 M_RETAIL 可读；使用业务表而非假设的 C_ORDER。
    private static final String PING_TABLE = "M_RETAIL";
    private static final TypeReference<Map<String, Object>> ROW_TYPE = new TypeReference<>() {
    };

    private final String baseUrl;
    private final String appkey;
    private final String appSecret;
    private final String envelope;
    private final int pageSize;
    private final int timeoutMs;
    private final List<String> allowedHosts;
    private final BosRateLimiter rateLimiter;
    private final QueryLimits limits;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public BosConnector(String baseUrl, String appkey, String appSecret, String envelope,
                        int pageSize, Duration timeout, int rateLimitPerMinute, List<String> allowedHosts) {
        this(baseUrl, appkey, appSecret, envelope, pageSize, timeout, rateLimitPerMinute, allowedHosts, null);
    }

    public BosConnector(String baseUrl, String appkey, String appSecret, String envelope,
                        int pageSize, Duration timeout, int rateLimitPerMinute, List<String> allowedHosts,
                        QueryLimits limits) {
        this.baseUrl = Objects.requireNonNull(baseUrl, "baseUrl");
        this.appkey = Objects.requireNonNull(appkey, "appkey");
        this.appSecret = Objects.requireNonNull(appSecret, "appSecret");
        this.envelope = normalizeEnvelope(envelope);
        if (pageSize <= 0) {
            throw new IllegalArgumentException("pageSize must be positive");
        }
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        this.pageSize = pageSize;
        this.timeoutMs = (int) timeout.toMillis();
        this.allowedHosts = allowedHosts == null ? List.of() : List.copyOf(allowedHosts);
        this.limits = limits;
        this.rateLimiter = new BosRateLimiter(rateLimitPerMinute);
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(timeout)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    }

    public BosPageResult query(BosQuery query) {
        Objects.requireNonNull(query, "query");
        List<Map<String, Object>> rows = new ArrayList<>();
        int offset = 0;
        int totalRows = -1;
        int pages = 0;

        while (true) {
            // Bos Query 的 start 为 0 基（官方文档：从结果集合的哪一行开始，从 0 计算）。
            PageData page = fetchPage(query.params(), offset, pageSize);
            rows.addAll(page.rows());
            pages++;

            if (totalRows < 0 && page.totalRows() >= 0) {
                totalRows = page.totalRows();
            }
            if (limits != null) {
                PartialResult guard = limits.evaluate(rows.size(), QueryLimits.estimateBytes(rows),
                    false, false, "");
                if (guard.truncated()) {
                    List<Map<String, Object>> kept = trimToLimits(rows, guard);
                    return new BosPageResult(kept, totalRows < 0 ? kept.size() : totalRows, pages,
                        true, false, guard.reason());
                }
            }
            if (page.rows().isEmpty() || page.rows().size() < pageSize) {
                break;
            }
            offset += page.rows().size();
            if (totalRows >= 0 && rows.size() >= totalRows) {
                break;
            }
            if (pages >= MAX_PAGES) {
                throw new BosProtocolException("Bos 分页次数超过安全上限");
            }
        }

        return new BosPageResult(rows, totalRows < 0 ? rows.size() : totalRows, pages);
    }

    /**
     * 单页读取：工具层按 offset / page_size 返回，不做全量拉取。要求 Bos 返回 count。
     */
    public BosPageResult queryPage(BosQuery query, int start, int range) {
        Objects.requireNonNull(query, "query");
        if (start < 0 || range <= 0) {
            throw new IllegalArgumentException("start must be >= 0 and range must be positive");
        }
        PageData page = fetchPage(query.params(), start, range);
        if (page.totalRows() < 0) {
            throw new BosProtocolException("Bos 响应缺少 count 字段");
        }
        if (limits != null) {
            PartialResult guard = limits.evaluate(page.rows().size(), QueryLimits.estimateBytes(page.rows()),
                false, false, "");
            if (guard.truncated()) {
                List<Map<String, Object>> kept = trimToLimits(page.rows(), guard);
                return new BosPageResult(kept, page.totalRows(), 1, true, false, guard.reason());
            }
        }
        return new BosPageResult(page.rows(), page.totalRows(), 1);
    }

    /**
     * 只取总数：count=true、range=1，避免为计数拉全量数据。
     */
    public int count(BosQuery query) {
        Objects.requireNonNull(query, "query");
        PageData page = fetchPage(query.params(), 1, 1);
        if (page.totalRows() < 0) {
            throw new BosProtocolException("Bos 响应缺少 count 字段");
        }
        return page.totalRows();
    }

    private PageData fetchPage(Map<String, Object> baseParams, int start, int range) {
        Map<String, Object> params = new LinkedHashMap<>(baseParams);
        params.put("start", start);
        params.put("range", range);
        params.put("count", true);

        BosResponse response = executeWithRetries("Query", params);
        JsonNode transaction = transaction(response.body());
        int code = transaction.path("code").asInt(-1);
        if (code != 0) {
            throw BosErrorMapper.transactionError(code, transaction.path("message").asText(""));
        }

        JsonNode page = transaction.path("rows");
        if (!page.isArray()) {
            throw new BosProtocolException("Bos 响应缺少 rows 字段");
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode row : page) {
            rows.add(toRow(row, params));
        }
        int totalRows = transaction.has("count") ? transaction.path("count").asInt(rows.size()) : -1;
        return new PageData(rows, totalRows);
    }

    public BosPing ping() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("table", PING_TABLE);
        params.put("columns", List.of("ID"));
        params.put("start", 0);
        params.put("range", 1);
        params.put("count", false);

        long begin = System.nanoTime();
        BosResponse response = executeWithRetries("Query", params);
        long latencyMs = (System.nanoTime() - begin) / 1_000_000;
        return new BosPing(true, latencyMs, response.version());
    }

    private BosResponse executeWithRetries(String command, Map<String, Object> params) {
        int attempt = 0;
        while (true) {
            rateLimiter.acquire();
            try {
                return execute(command, params);
            } catch (BosTimeoutException e) {
                if (attempt >= MAX_RETRIES) {
                    throw e;
                }
            } catch (BosProtocolException e) {
                if (!e.retryable() || attempt >= MAX_RETRIES) {
                    throw e;
                }
            }
            attempt++;
            sleepBeforeRetry();
        }
    }

    private BosResponse execute(String command, Map<String, Object> params) {
        ensureAllowedHost();
        String timestamp = BosSigner.timestamp(Instant.now());
        String sign = BosSigner.sign(appkey, timestamp, appSecret);

        Object body = "v2".equals(envelope)
            ? BosEnvelope.v2(command, params)
            : BosEnvelope.v08(command, params);

        HttpRequest request;
        try {
            // 官方 SDK 与 rest.js 均使用 form-urlencoded，认证参数与 transactions 放在表单体中。
            String transactions = objectMapper.writeValueAsString(body);
            String form = "sip_appkey=" + encode(appkey)
                + "&sip_timestamp=" + encode(timestamp)
                + "&sip_sign=" + sign
                + "&transactions=" + encode(transactions);
            request = HttpRequest.newBuilder(URI.create(baseUrl))
                .timeout(Duration.ofMillis(timeoutMs))
                .header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        } catch (IOException e) {
            throw new BosProtocolException("Bos 请求构建失败", e, false);
        }

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException e) {
            throw new BosTimeoutException("Bos 请求超时", e);
        } catch (IOException e) {
            throw new BosProtocolException("Bos 请求失败", e, true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BosTimeoutException("Bos 请求被中断", e);
        }

        int status = response.statusCode();
        if (status == 401 || status == 403) {
            throw new BosAuthException("Bos 认证失败（HTTP " + status + "）");
        }
        if (status == 429) {
            throw new BosRateLimitedException("Bos 服务端限流（HTTP 429）");
        }
        if (status >= 500) {
            throw new BosProtocolException("Bos 服务端错误（HTTP " + status + "）", true);
        }
        if (status / 100 != 2) {
            throw new BosProtocolException("Bos 请求被拒绝（HTTP " + status + "）");
        }

        String sipStatus = response.headers().firstValue("sip_status").orElse("");
        if (!"9999".equals(sipStatus)) {
            throw BosErrorMapper.sipStatus(sipStatus);
        }

        JsonNode bodyNode;
        try {
            bodyNode = objectMapper.readTree(response.body());
        } catch (IOException e) {
            throw new BosProtocolException("Bos 响应不是合法 JSON", e, false);
        }
        if (bodyNode == null || !bodyNode.isArray()) {
            throw new BosProtocolException("Bos 响应不是 transaction 数组");
        }
        return new BosResponse(bodyNode, response.headers().firstValue("sip_version").orElse(null));
    }

    private void ensureAllowedHost() {
        URI uri;
        try {
            uri = URI.create(baseUrl);
        } catch (IllegalArgumentException e) {
            throw new BosProtocolException("Bos 地址不合法");
        }
        String host = uri.getHost();
        if (host == null || uri.getScheme() == null) {
            throw new BosProtocolException("Bos 地址缺少主机名");
        }
        boolean allowed = allowedHosts.stream().anyMatch(candidate -> candidate.equalsIgnoreCase(host));
        if (!allowed) {
            throw new BosProtocolException("Bos 主机不在 SSRF 白名单内");
        }
    }

    private JsonNode transaction(JsonNode body) {
        if (!body.isArray() || body.isEmpty()) {
            throw new BosProtocolException("Bos 响应缺少 transaction");
        }
        return body.get(0);
    }

    private Map<String, Object> toRow(JsonNode row, Map<String, Object> params) {
        if (row.isObject()) {
            return objectMapper.convertValue(row, ROW_TYPE);
        }
        if (row.isArray()) {
            List<?> columns = params.get("columns") instanceof List<?> list ? list : List.of();
            Map<String, Object> mapped = new LinkedHashMap<>();
            for (int i = 0; i < row.size(); i++) {
                String key = i < columns.size() ? String.valueOf(columns.get(i)) : "c" + i;
                mapped.put(key, objectMapper.convertValue(row.get(i), Object.class));
            }
            return mapped;
        }
        throw new BosProtocolException("Bos 返回行格式不正确");
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String normalizeEnvelope(String value) {
        String normalized = value == null ? "v08" : value.trim().toLowerCase();
        if (!"v08".equals(normalized) && !"v2".equals(normalized)) {
            throw new IllegalArgumentException("unsupported envelope: " + value);
        }
        return normalized;
    }

    private static void sleepBeforeRetry() {
        try {
            Thread.sleep(RETRY_BACKOFF_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BosTimeoutException("Bos 重试被中断", e);
        }
    }

    /**
     * 达到护栏上限时按行数与字节双重收敛，返回的行数必须与 truncated 标记一致。
     */
    private List<Map<String, Object>> trimToLimits(List<Map<String, Object>> rows, PartialResult guard) {
        int rowCap = Math.min(guard.rowsReturned(), rows.size());
        long bytes = 0;
        int count = 0;
        for (Map<String, Object> row : rows) {
            if (count >= rowCap) {
                break;
            }
            long size = QueryLimits.estimateBytes(row);
            if (bytes + size > limits.maxBytes()) {
                break;
            }
            bytes += size;
            count++;
        }
        return List.copyOf(rows.subList(0, count));
    }

    public record BosQuery(Map<String, Object> params) {
        public BosQuery {
            params = Map.copyOf(Objects.requireNonNull(params, "params"));
        }
    }

    /**
     * 分页结果：truncated/partial 表示本次返回不是全量，reason 记录行数/字节/来源原因。
     */
    public record BosPageResult(List<Map<String, Object>> rows, int totalRows, int pages,
                                boolean truncated, boolean partial, String reason) {
        public BosPageResult(List<Map<String, Object>> rows, int totalRows, int pages) {
            this(rows, totalRows, pages, false, false, "");
        }
    }

    public record BosPing(boolean ok, long latencyMs, String version) {
    }

    private record BosResponse(JsonNode body, String version) {
    }

    private record PageData(List<Map<String, Object>> rows, int totalRows) {
    }

    public static class BosAuthException extends RuntimeException {
        public BosAuthException(String message) {
            super(message);
        }
    }

    public static class BosTimeoutException extends RuntimeException {
        public BosTimeoutException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static class BosRateLimitedException extends RuntimeException {
        public BosRateLimitedException(String message) {
            super(message);
        }
    }

    public static class BosProtocolException extends RuntimeException {

        private final boolean retryable;

        public BosProtocolException(String message) {
            this(message, null, false);
        }

        public BosProtocolException(String message, boolean retryable) {
            this(message, null, retryable);
        }

        public BosProtocolException(String message, Throwable cause, boolean retryable) {
            super(message, cause);
            this.retryable = retryable;
        }

        public boolean retryable() {
            return retryable;
        }
    }
}
