package com.cdagent.guard;

import com.cdagent.aggregate.AggregationEngine;
import com.cdagent.aggregate.AggregationRequest;
import com.cdagent.aggregate.AggregationResult;
import com.cdagent.aggregate.ErpRowSource;
import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 行数/字节截断、部分失败原因必填、超时异常与汇总引擎护栏接入。
 */
class QueryLimitsTest {

    private static final String VERSION = "2026.12-provisional";
    private ConcurrencyLimiter defaults;

    @BeforeEach
    void setUp() {
        defaults = limiter(QueryGuardProperties.DEFAULT_MAX_ROWS, QueryGuardProperties.DEFAULT_MAX_BYTES,
            Duration.ofSeconds(1));
    }

    @AfterEach
    void tearDown() {
        defaults.close();
    }

    @Test
    void twoHundredThousandAndOneRowsTriggersTruncation() {
        PartialResult result = defaults.evaluate(200_001, 1_000, false, false, "");

        assertTrue(result.truncated());
        assertFalse(result.partial());
        assertEquals(200_000, result.rowsReturned());
        assertEquals("row_limit_exceeded", result.reason());
    }

    @Test
    void bytesOverLimitTriggersTruncation() {
        PartialResult result = defaults.evaluate(10, QueryGuardProperties.DEFAULT_MAX_BYTES + 1,
            false, false, "");

        assertTrue(result.truncated());
        assertEquals("byte_limit_exceeded", result.reason());
    }

    @Test
    void partialFailureRequiresReason() {
        ConcurrencyLimiter limiter = limiter(100, 1024, Duration.ofSeconds(1));
        try {
            assertThrows(IllegalArgumentException.class,
                () -> limiter.evaluate(1, 10, false, true, ""));
            PartialResult result = limiter.evaluate(1, 10, false, true, "page 2 failed");
            assertTrue(result.partial());
            assertEquals("page 2 failed", result.reason());
            assertFalse(result.truncated());
        } finally {
            limiter.close();
        }
    }

    @Test
    void timeoutThrowsAsyncEligibleException() {
        ConcurrencyLimiter limiter = limiter(100, 1024, Duration.ofMillis(50));
        try {
            QueryLimits.ToolTimeoutException error = assertThrows(QueryLimits.ToolTimeoutException.class,
                () -> limiter.runWithTimeout(() -> {
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return "late";
                }));
            assertTrue(error.asyncEligible());
        } finally {
            limiter.close();
        }
    }

    @Test
    void timeoutDoesNotAffectFastCall() {
        assertEquals("ok", defaults.runWithTimeout(() -> "ok"));
    }

    @Test
    void aggregationEngineStopsAtRowLimit() throws Exception {
        List<Map<String, Object>> rows = sampleRows();
        ConcurrencyLimiter limiter = limiter(3, QueryGuardProperties.DEFAULT_MAX_BYTES, Duration.ofSeconds(1));
        try {
            AggregationEngine engine = new AggregationEngine(limiter);
            AggregationResult result = engine.aggregate(request(),
                source -> ErpRowSource.RowBatch.fixed(rows));

            assertTrue(result.truncated());
            assertEquals(3, result.includedRows());
            assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("row_limit_exceeded")));
        } finally {
            limiter.close();
        }
    }

    @Test
    void aggregationEnginePreservesPartialReason() throws Exception {
        List<Map<String, Object>> rows = sampleRows();
        AggregationEngine engine = new AggregationEngine();
        OffsetDateTime now = OffsetDateTime.now();
        AggregationResult result = engine.aggregate(request(), source ->
            new ErpRowSource.RowBatch(rows, false, true, now, "page 2 failed"));

        assertTrue(result.partial());
        assertFalse(result.truncated());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("page 2 failed")));
    }

    private static ConcurrencyLimiter limiter(int maxRows, long maxBytes, Duration timeout) {
        return new ConcurrencyLimiter(new QueryGuardProperties(maxRows, maxBytes, timeout,
            Duration.ofMinutes(10), 10, 2, 100));
    }

    private static AggregationRequest request() {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        ScopeContext scope = new ScopeContext(UUID.fromString("11111111-1111-1111-1111-111111111111"),
            UUID.randomUUID(), List.of("A01", "A02"), List.of("C01", "C02"), Map.of(),
            now, now.plusSeconds(3600), "t8-test");
        ToolContext context = new ToolContext(scope.tenantId(), scope.userId(),
            Set.of("analyst"), scope, "t8-test");
        return new AggregationRequest(context, "V_RETAIL", metrics(),
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4));
    }

    private static List<MetricDefinition> metrics() {
        return List.of(metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2));
    }

    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(),
            UUID.fromString("11111111-1111-1111-1111-111111111111"), code, name, List.of(),
            "t8 fixture", "fixture", Map.of(), List.of("day", "store", "category"),
            List.of("TYPE in (1,2)", "ISACTIVE equals Y"), List.of(), unit, precision,
            unit.equals("amount") ? "CNY" : null, "待定", VERSION,
            LocalDate.of(2026, 12, 1), "未对账", "t8");
    }

    private List<Map<String, Object>> sampleRows() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("/aggregate/retail-sample.json")) {
            assertNotNull(input);
            return new ObjectMapper().readValue(input, new TypeReference<List<Map<String, Object>>>() {
            });
        }
    }
}
