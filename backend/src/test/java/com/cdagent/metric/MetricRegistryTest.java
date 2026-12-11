package com.cdagent.metric;

import com.cdagent.db.PostgresTestSupport;
import com.cdagent.testsupport.AbstractIntegrationTest;
import com.cdagent.testsupport.AuthFixtures;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 指标字典：8 个暂定口径可解析、别名解析、未定义/多版本显式拒绝、历史版本不被新版本改写。
 */
class MetricRegistryTest extends AbstractIntegrationTest {

    private static final String PROVISIONAL = "2026.12-provisional";

    @Autowired
    MetricRegistry metricRegistry;

    @Autowired
    MetricRepository metricRepository;

    @Test
    void resolvesAllEightProvisionalMetrics() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("零售数量", "retail_quantity");
        expected.put("零售金额", "retail_amount");
        expected.put("吊牌金额", "tag_amount");
        expected.put("折扣率", "discount_rate");
        expected.put("客单价", "avg_ticket");
        expected.put("期末库存数量", "closing_inventory_qty");
        expected.put("库存金额", "inventory_amount");
        expected.put("售罄率", "sell_through_rate");

        for (Map.Entry<String, String> entry : expected.entrySet()) {
            MetricDefinition metric = metricRegistry.resolve(AuthFixtures.TENANT_A, entry.getKey());
            assertEquals(entry.getValue(), metric.code(), entry.getKey());
            assertEquals(PROVISIONAL, metric.version());
            assertEquals("待定", metric.owner());
            assertEquals("未对账", metric.reconciliation());
        }
        assertEquals(8, expected.size());
    }

    @Test
    void resolvesByAlias() {
        assertEquals("sell_through_rate", metricRegistry.resolve(AuthFixtures.TENANT_A, "售罄").code());
        assertEquals("retail_amount", metricRegistry.resolve(AuthFixtures.TENANT_A, "销售额").code());
    }

    @Test
    void unknownMetricUsesFixedUndefinedMessage() {
        MetricUndefinedException error = assertThrows(MetricUndefinedException.class,
            () -> metricRegistry.resolve(AuthFixtures.TENANT_A, "毛利率"));

        assertTrue(error.getMessage().contains("口径未定义"));
    }

    @Test
    void multipleVersionsRequireExplicitSelection() {
        UUID tenantId = newTenant();
        MetricDefinition v1 = sample(tenantId, "retail_quantity", "零售数量", "v1", "sum(QTY)");
        metricRepository.insert(v1);
        metricRepository.insert(copyWith(v1, "v2", "sum(QTY) - returns"));

        MetricAmbiguousException ambiguous = assertThrows(MetricAmbiguousException.class,
            () -> metricRegistry.resolve(tenantId, "零售数量"));
        assertTrue(ambiguous.getCandidates().stream().anyMatch(candidate -> candidate.endsWith("@v2")),
            "candidates must include both versions");

        assertEquals("sum(QTY)", metricRegistry.resolve(tenantId, "零售数量", "v1").formula());
        assertEquals("sum(QTY) - returns", metricRegistry.resolve(tenantId, "零售数量", "v2").formula());
    }

    @Test
    void historicalSnapshotDoesNotChangeAfterNewVersion() {
        UUID tenantId = newTenant();
        MetricDefinition v1 = sample(tenantId, "retail_amount", "零售金额", "v1", "sum(TOT_AMT_ACTUAL)");
        metricRepository.insert(v1);
        metricRepository.insert(copyWith(v1, "v2", "sum(TOT_AMT_ACTUAL) * 1.0"));

        MetricDefinition historical = metricRegistry.resolve(tenantId, "零售金额", "v1");

        assertEquals("sum(TOT_AMT_ACTUAL)", historical.formula());
        assertEquals("待定", historical.owner());
    }

    @Test
    void tenantWithoutMetricsIsUndefined() {
        UUID tenantId = newTenant();

        assertThrows(MetricUndefinedException.class, () -> metricRegistry.resolve(tenantId, "零售数量"));
    }

    @Test
    void appAccountCannotRewriteHistoricalMetric() {
        JdbcClient app = JdbcClient.create(PostgresTestSupport.dataSource());

        assertThrows(RuntimeException.class, () -> app.sql(
                "update metric_definition set formula = 'tampered' where tenant_id = :tenant")
            .param("tenant", AuthFixtures.TENANT_A)
            .update());
    }

    private static UUID newTenant() {
        UUID tenantId = UUID.randomUUID();
        JdbcClient.create(PostgresTestSupport.adminDataSource())
            .sql("insert into tenant (id, code, name) values (:id, :code, :name)")
            .param("id", tenantId)
            .param("code", "t5-" + tenantId.toString().substring(0, 8))
            .param("name", "T5 测试租户")
            .update();
        return tenantId;
    }

    private static MetricDefinition sample(UUID tenantId, String code, String name, String version,
                                           String formula) {
        return new MetricDefinition(UUID.randomUUID(), tenantId, code, name,
            java.util.List.of("别名"), "测试定义", formula,
            Map.of("table", "V_RETAIL", "field", "QTY"),
            java.util.List.of("day", "store"), java.util.List.of(), java.util.List.of(),
            "quantity", 0, null, "待定", version,
            java.time.LocalDate.of(2026, 12, 1), "未对账", "测试");
    }

    private static MetricDefinition copyWith(MetricDefinition metric, String version, String formula) {
        return new MetricDefinition(UUID.randomUUID(), metric.tenantId(), metric.code(), metric.name(),
            metric.aliases(), metric.definition(), formula, metric.source(), metric.grain(),
            metric.filters(), metric.exclusions(), metric.unit(), metric.precision(), metric.currency(),
            metric.owner(), version, metric.effectiveFrom(), metric.reconciliation(), metric.notes());
    }
}
