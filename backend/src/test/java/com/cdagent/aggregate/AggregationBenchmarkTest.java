package com.cdagent.aggregate;

import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 20 万行基准：流式内存汇总，断言 ≤30s，并打印实际耗时与堆占用。
 * 超 20 万行进入 T8 的截断/异步标记，本任务不实现异步执行。
 */
class AggregationBenchmarkTest {

    private static final int ROWS = 200_000;
    private static final long BUDGET_MS = 30_000;
    private static final String VERSION = "2026.12-provisional";

    @Test
    void aggregatesTwoHundredThousandRowsWithinBudget() {
        List<Map<String, Object>> rows = generate(ROWS);
        long heapBefore = usedHeapMb();

        AggregationEngine engine = new AggregationEngine();
        long begin = System.nanoTime();
        AggregationResult result = engine.aggregate(request(), request -> ErpRowSource.RowBatch.fixed(rows));
        long durationMs = (System.nanoTime() - begin) / 1_000_000;
        long heapAfter = usedHeapMb();

        System.out.printf("benchmark rows=%d duration_ms=%d heap_used_mb=%d%n",
            ROWS, durationMs, heapAfter - heapBefore);

        assertEquals(ROWS, result.includedRows());
        assertEquals(2, result.groups().size());
        assertDecimal("200000", metric(result.total(), "retail_quantity"));
        assertDecimal("18000000", metric(result.total(), "retail_amount"));
        assertDecimal("20000000", metric(result.total(), "tag_amount"));
        assertTrue(durationMs <= BUDGET_MS,
            "aggregation must finish within " + BUDGET_MS + "ms but took " + durationMs + "ms");
    }

    private static List<Map<String, Object>> generate(int count) {
        List<Map<String, Object>> rows = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("C_STORE_ID", "A01");
            row.put("C_CATEGORY_ID", i % 2 == 0 ? "C01" : "C02");
            row.put("BILLDATE", "20261201");
            row.put("TYPE", 1);
            row.put("QTY", 1);
            row.put("PRICELIST", 100);
            row.put("TOT_AMT_LIST", 100);
            row.put("TOT_AMT_ACTUAL", 90);
            row.put("ISACTIVE", "Y");
            row.put("M_RETAIL_ID", "R" + i);
            rows.add(row);
        }
        return rows;
    }

    private static AggregationRequest request() {
        Instant now = Instant.parse("2026-12-12T00:00:00Z");
        ScopeContext scope = new ScopeContext(UUID.fromString("11111111-1111-1111-1111-111111111111"),
            UUID.randomUUID(), List.of("A01"), List.of("C01", "C02"), Map.of(),
            now, now.plusSeconds(3600), "t6-bench");
        ToolContext context = new ToolContext(scope.tenantId(), scope.userId(),
            Set.of("analyst"), scope, "t6-bench");
        return new AggregationRequest(context, "V_RETAIL", metrics(),
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1));
    }

    private static List<MetricDefinition> metrics() {
        return List.of(
            metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2),
            metric("tag_amount", "吊牌金额", "amount", 2));
    }

    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(),
            UUID.fromString("11111111-1111-1111-1111-111111111111"), code, name, List.of(),
            "benchmark", "benchmark", Map.of(), List.of("day", "store", "category"), List.of(),
            List.of(), unit, precision, unit.equals("amount") ? "CNY" : null,
            "待定", VERSION, LocalDate.of(2026, 12, 1), "未对账", "benchmark");
    }

    private static BigDecimal metric(AggregationResult.Group group, String code) {
        BigDecimal value = group.metrics().get(code);
        assertNotNull(value, "metric " + code + " must be present");
        return value;
    }

    private static void assertDecimal(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
            "expected " + expected + " but was " + actual.toPlainString());
    }

    private static long usedHeapMb() {
        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() / (1024 * 1024);
    }
}
