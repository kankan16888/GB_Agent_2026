package com.cdagent.aggregate;

import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 固定脚本入口：读取仓库内夹具，按 3 个核心指标输出 L1 汇总与耗时。
 * 该结果来自夹具，不代表真实 Bos 数据；真实取数未联调时必须在证据中记 BLOCKED。
 */
public final class AggregationMain {

    private static final String DEFAULT_FIXTURE = "backend/src/test/resources/aggregate/retail-sample.json";
    private static final String VERSION = "2026.12-provisional";
    private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private AggregationMain() {
    }

    public static void main(String[] args) throws IOException {
        Path fixture = Path.of(args.length > 0 ? args[0] : DEFAULT_FIXTURE);
        if (!Files.exists(fixture)) {
            System.out.println("BLOCKED: fixture missing " + fixture);
            return;
        }
        List<Map<String, Object>> rows = new ObjectMapper().readValue(Files.readAllBytes(fixture),
            new TypeReference<List<Map<String, Object>>>() {
            });

        Instant issuedAt = Instant.now();
        ScopeContext scope = new ScopeContext(TENANT_A, UUID.randomUUID(),
            List.of("A01", "A02"), List.of("C01", "C02"), Map.of(),
            issuedAt, issuedAt.plusSeconds(3600), "t6-main");
        ToolContext context = new ToolContext(TENANT_A, scope.userId(), Set.of("analyst"), scope, "t6-main");
        AggregationRequest request = new AggregationRequest(context, "V_RETAIL", metrics(),
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4));

        AggregationResult result = new AggregationEngine()
            .aggregate(request, source -> ErpRowSource.RowBatch.fixed(rows));

        System.out.println("CDAgent S2-T6 local aggregation (fixture)");
        System.out.printf("table=%s metric_version=%s source=%s%n",
            result.table(), result.metricVersion(), fixture);
        System.out.printf(
            "source_rows=%d included_rows=%d invalid_rows=%d date_filtered=%d scope_filtered=%d caliber_filtered=%d%n",
            result.sourceRows(), result.includedRows(), result.invalidRows(),
            result.dateFilteredRows(), result.scopeFilteredRows(), result.caliberFilteredRows());
        for (AggregationResult.Group group : result.groups()) {
            System.out.println(format(group));
        }
        System.out.println("total " + format(result.total()));
        System.out.printf("duration_ms=%d truncated=%s partial=%s warnings=%d%n",
            result.durationMs(), result.truncated(), result.partial(), result.warnings().size());
        // 控制台编码在 Windows 下不稳定，证据只记录告警数量；告警内容由测试断言。
        System.out.println("note=fixture-only; real Bos aggregation BLOCKED until credentials and range filters are confirmed");
    }

    private static String format(AggregationResult.Group group) {
        Map<String, Object> parts = new LinkedHashMap<>();
        parts.put("store", group.dimensions().getOrDefault("store", "ALL"));
        parts.put("category", group.dimensions().getOrDefault("category", "ALL"));
        parts.put("rows", group.rows());
        group.metrics().forEach((code, value) -> parts.put(code, value == null ? "null" : value.toPlainString()));
        StringBuilder line = new StringBuilder("group");
        parts.forEach((key, value) -> line.append(' ').append(key).append('=').append(value));
        return line.toString();
    }

    private static List<MetricDefinition> metrics() {
        return List.of(
            metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2),
            metric("tag_amount", "吊牌金额", "amount", 2));
    }

    /**
     * 与 V7 种子一致的暂定口径快照；仅用于夹具入口，不写库、不代替指标字典解析。
     */
    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(), TENANT_A, code, name, List.of(),
            "fixture main", "fixture main", Map.of(), List.of("day", "store", "category"),
            List.of("TYPE in (1,2)", "ISACTIVE equals Y"), List.of(), unit, precision,
            unit.equals("amount") ? "CNY" : null, "待定", VERSION,
            LocalDate.of(2026, 12, 1), "未对账", "S2-T6 夹具入口");
    }
}
