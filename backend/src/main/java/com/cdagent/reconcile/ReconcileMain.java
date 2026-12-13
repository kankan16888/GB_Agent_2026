package com.cdagent.reconcile;

import com.cdagent.aggregate.AggregationRequest;
import com.cdagent.aggregate.ErpRowSource;
import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 固定脚本入口：读取平台夹具与 L1/L2/L3 基准，跑三级对账并生成
 * docs/s2/evidence/t7-reconcile-report.md，同时把 JSON 报告打印到标准输出。
 * 当前基准来自仓库夹具；真实客户报表缺失时报告必须标注 BLOCKED，不得记为已对账。
 */
public final class ReconcileMain {

    private static final String PLATFORM_FIXTURE = "backend/src/test/resources/aggregate/retail-sample.json";
    private static final String BASELINE_DIR = "backend/src/test/resources/reconcile";
    private static final String REPORT_PATH = "docs/s2/evidence/t7-reconcile-report.md";
    private static final String VERSION = "2026.12-provisional";
    private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private ReconcileMain() {
    }

    public static void main(String[] args) throws IOException {
        Path platformFixture = Path.of(PLATFORM_FIXTURE);
        Path baselineDir = Path.of(BASELINE_DIR);
        Path reportPath = Path.of(REPORT_PATH);
        if (!Files.exists(platformFixture) || !Files.exists(baselineDir.resolve("baseline-l1.json"))) {
            System.out.println("BLOCKED: fixture missing " + platformFixture + " or " + baselineDir);
            return;
        }

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        List<Map<String, Object>> rows = mapper.readValue(Files.readAllBytes(platformFixture),
            new TypeReference<List<Map<String, Object>>>() {
            });
        Reconciler.BaselineL1 baselineL1 = mapper.readValue(
            Files.readAllBytes(baselineDir.resolve("baseline-l1.json")), Reconciler.BaselineL1.class);
        List<Reconciler.BaselineL2> baselineL2 = mapper.readValue(
            Files.readAllBytes(baselineDir.resolve("baseline-l2.json")),
            new TypeReference<List<Reconciler.BaselineL2>>() {
            });
        List<Reconciler.BaselineL3> baselineL3 = mapper.readValue(
            Files.readAllBytes(baselineDir.resolve("baseline-l3.json")),
            new TypeReference<List<Reconciler.BaselineL3>>() {
            });

        Instant issuedAt = Instant.now();
        ScopeContext scope = new ScopeContext(TENANT_A, UUID.randomUUID(),
            List.of("A01", "A02"), List.of("C01", "C02"), Map.of(),
            issuedAt, issuedAt.plusSeconds(3600), "t7-main");
        ToolContext context = new ToolContext(TENANT_A, scope.userId(), Set.of("analyst"), scope, "t7-main");
        AggregationRequest platform = new AggregationRequest(context, "V_RETAIL", metrics(),
            LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4));

        Reconciler.Request request = new Reconciler.Request(platform,
            source -> ErpRowSource.RowBatch.fixed(rows), baselineL1, baselineL2, baselineL3);
        ReconciliationReport report = new Reconciler().reconcile(request);

        System.out.println(report.toJson(mapper));

        String markdown = report.toMarkdown()
            + "## 结论边界\n\n"
            + "BLOCKED: customer baseline missing（当前仅对仓库夹具通过，不代表客户口径已对账）。\n";
        Files.createDirectories(reportPath.getParent());
        Files.writeString(reportPath, markdown, StandardCharsets.UTF_8);
        System.out.println("report=" + reportPath);
        System.out.println("BLOCKED: customer baseline missing; fixture-only reconciliation");
    }

    private static List<MetricDefinition> metrics() {
        return List.of(
            metric("retail_quantity", "零售数量", "quantity", 0),
            metric("retail_amount", "零售金额", "amount", 2),
            metric("tag_amount", "吊牌金额", "amount", 2));
    }

    /**
     * 与 V7 种子一致的暂定口径快照；仅用于夹具入口，不写库。
     */
    private static MetricDefinition metric(String code, String name, String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(), TENANT_A, code, name, List.of(),
            "fixture main", "fixture main", Map.of(), List.of("day", "store", "category"),
            List.of("TYPE in (1,2)", "ISACTIVE equals Y"), List.of(), unit, precision,
            unit.equals("amount") ? "CNY" : null, "待定", VERSION,
            LocalDate.of(2026, 12, 1), "未对账", "S2-T7 夹具入口");
    }
}
