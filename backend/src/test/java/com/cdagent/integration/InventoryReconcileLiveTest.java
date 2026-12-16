package com.cdagent.integration;

import com.cdagent.erp.bos.BosConnector;
import com.cdagent.erp.bos.BosQueryExpression;
import com.cdagent.inventory.InventoryBackCalculator;
import com.cdagent.inventory.InventoryFlowRow;
import com.cdagent.inventory.InventoryMetricCalculator;
import com.cdagent.inventory.InventorySnapshotRow;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * B2 库存指标真实对账（环境变量门控）：V_FA_V_STORAGE1 当前快照 + FA_STORAGE_FTP 流水反算，
 * 与客户基准《B2-基准报表模板_v1.xlsx》（快照 2026-12-15）对比并输出逐项差异。
 *
 * <p>需要 BOS_BASE_URL、BOS_APPKEY、BOS_APPSECRET（Bos 要求密码 MD5）、BOS_ENVELOPE（默认 v08）；
 * 可选 BOS_PAGE_SLEEP_MS（默认 10000，规避服务端限流 BK2）。全部查询带 orderby ID 升序，
 * 保证分页稳定。库存金额因成本价列未定位（BK1）本轮不可复算，如实标注 BLOCKED，不推算。</p>
 *
 * <p>已确认的基准差异（详见 docs/s2/B2/B2-对账报告.md）：12-15 合计平台 9741 vs 基准 9736（+5，
 * 集中在 3101/3166/3167 的 5 个款号各 +1，疑为基准导出时点 12-16 07:25 后的单据补录）；
 * 11-30 基准值为「12 月期末 + 12 月净零售」推算，不是流水反算值。</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfEnvironmentVariable(named = "BOS_BASE_URL", matches = ".+")
class InventoryReconcileLiveTest {

    private static final String VIEW_TABLE = "V_FA_V_STORAGE1";
    private static final String FLOW_TABLE = "FA_STORAGE_FTP";
    private static final String PRODUCT_TABLE = "M_PRODUCT";
    private static final String STORE_ID = "347";
    private static final LocalDate SNAPSHOT_DATE = LocalDate.of(2026, 12, 15);
    private static final LocalDate NOV_END = LocalDate.of(2026, 11, 30);
    private static final long PAGE_SLEEP_MS = Long.getLong("BOS_PAGE_SLEEP_MS", 10_000L);
    private static final int PAGE_RANGE = 1000;
    private static final long L1_TOLERANCE = 10;
    /** 基准报表导出时间（《B2-基准报表模板_v1.xlsx》元数据：北京时间 2026-12-16 07:25）。 */
    private static final String BASELINE_EXPORT_TIME = "2026-12-16 07:25";

    // 基准（《B2-基准报表模板_v1.xlsx》，owner GB/IT 2026-12-16 签字，S2-B2-v1）
    private static final BigDecimal BASELINE_L1_QTY = new BigDecimal("9736");
    private static final Map<String, BigDecimal> BASELINE_L2_DEC = Map.of(
        "3101", new BigDecimal("1710"), "3166", new BigDecimal("1014"),
        "3167", new BigDecimal("236"), "3485", new BigDecimal("63"),
        "3510", new BigDecimal("752"), "3511", new BigDecimal("312"));
    private static final Map<String, BigDecimal> BASELINE_L2_DEC_ALL = Map.ofEntries(
        Map.entry("3101", new BigDecimal("1710")), Map.entry("3166", new BigDecimal("1014")),
        Map.entry("3167", new BigDecimal("236")), Map.entry("3168", new BigDecimal("156")),
        Map.entry("3169", new BigDecimal("162")), Map.entry("3252", new BigDecimal("194")),
        Map.entry("3485", new BigDecimal("63")), Map.entry("3509", new BigDecimal("5137")),
        Map.entry("3510", new BigDecimal("752")), Map.entry("3511", new BigDecimal("312")));
    private static final Map<String, BigDecimal> BASELINE_L2_NOV = Map.of(
        "3101", new BigDecimal("1896"), "3166", new BigDecimal("1119"),
        "3167", new BigDecimal("293"), "3485", new BigDecimal("70"),
        "3510", new BigDecimal("781"), "3511", new BigDecimal("328"));
    private static final Map<String, BigDecimal> BASELINE_NET_RETAIL_DEC = Map.of(
        "3101", new BigDecimal("186"), "3166", new BigDecimal("105"),
        "3167", new BigDecimal("57"), "3485", new BigDecimal("7"),
        "3510", new BigDecimal("29"), "3511", new BigDecimal("16"));
    private static final Map<String, BigDecimal> BASELINE_NET_RETAIL_NOV = Map.of(
        "3101", new BigDecimal("469"), "3166", new BigDecimal("339"),
        "3167", new BigDecimal("153"), "3485", new BigDecimal("28"),
        "3510", new BigDecimal("58"), "3511", new BigDecimal("54"));
    private static final Map<String, BigDecimal> BASELINE_RATE_DEC = Map.of(
        "3101", new BigDecimal("0.10"), "3166", new BigDecimal("0.09"),
        "3167", new BigDecimal("0.19"), "3485", new BigDecimal("0.10"),
        "3510", new BigDecimal("0.04"), "3511", new BigDecimal("0.05"));
    private static final Map<String, BigDecimal> BASELINE_RATE_NOV = Map.of(
        "3101", new BigDecimal("0.20"), "3166", new BigDecimal("0.23"),
        "3167", new BigDecimal("0.34"), "3485", new BigDecimal("0.29"),
        "3510", new BigDecimal("0.07"), "3511", new BigDecimal("0.14"));

    private BosConnector connector;

    @BeforeAll
    void setUp() {
        String baseUrl = env("BOS_BASE_URL");
        String appkey = env("BOS_APPKEY");
        String appSecret = env("BOS_APPSECRET");
        String envelope = System.getenv().getOrDefault("BOS_ENVELOPE", "v08");
        connector = new BosConnector(baseUrl, appkey, appSecret, envelope, PAGE_RANGE,
            Duration.ofSeconds(90), 240, List.of(URI.create(baseUrl).getHost()));
        System.out.println("[b2] host=" + URI.create(baseUrl).getHost()
            + " envelope=" + envelope + " page_sleep_ms=" + PAGE_SLEEP_MS);
    }

    @Test
    void reconcileInventoryAgainstBaseline() {
        List<Map<String, Object>> snapshotRows = pullAll(VIEW_TABLE,
            List.of("ID", "QTY", "AMT_PRICEQTY", "C_STORE_ID", "M_PRODUCT_ID",
                "M_PRODUCTALIAS_ID", "M_PRODUCT_ID;M_DIM4_ID", "M_PRODUCT_ID;NAME"),
            BosQueryExpression.leaf("C_STORE_ID", STORE_ID));
        List<Map<String, Object>> flowRows = pullAll(FLOW_TABLE,
            List.of("ID", "CHANGEDATE", "BILLDATE", "CREATIONDATE", "C_STORE_ID", "M_PRODUCT_ID",
                "QTYCHANGE", "BILLTYPE", "DOCTYPE", "DOCNO"),
            BosQueryExpression.allOf(List.of(
                BosQueryExpression.leaf("C_STORE_ID", STORE_ID),
                BosQueryExpression.leaf("CHANGEDATE", "20261201~99991231"))));

        assertUniqueIds("snapshot", snapshotRows);
        assertUniqueIds("flows", flowRows);

        List<InventorySnapshotRow> snapshot = new ArrayList<>();
        Set<String> snapshotProducts = new HashSet<>();
        for (Map<String, Object> row : snapshotRows) {
            snapshot.add(new InventorySnapshotRow(STORE_ID, text(row, "M_PRODUCT_ID"),
                text(row, "M_PRODUCTALIAS_ID"), textOrNull(row, "M_PRODUCT_ID;M_DIM4_ID"),
                number(row, "QTY"), number(row, "AMT_PRICEQTY")));
            snapshotProducts.add(text(row, "M_PRODUCT_ID"));
        }
        List<InventoryFlowRow> flows = new ArrayList<>();
        List<InventoryFlowRow> latePostings = new ArrayList<>();
        List<String> latePostingTexts = new ArrayList<>();
        int dateDivergence = 0;
        for (Map<String, Object> row : flowRows) {
            LocalDate changeDate = InventoryFlowRow.parseDate(row.get("CHANGEDATE"));
            LocalDate billDate = row.get("BILLDATE") == null ? null
                : InventoryFlowRow.parseDate(row.get("BILLDATE"));
            if (billDate != null && !billDate.equals(changeDate)) {
                dateDivergence++;
            }
            InventoryFlowRow flow = new InventoryFlowRow(changeDate, STORE_ID,
                text(row, "M_PRODUCT_ID"), number(row, "QTYCHANGE"));
            flows.add(flow);
            String createdAt = text(row, "CREATIONDATE");
            if (createdAt.compareTo(BASELINE_EXPORT_TIME) > 0
                && !changeDate.isAfter(SNAPSHOT_DATE)) {
                // 基准表导出后才补录、且 CHANGEDATE 回填到 12-15 及以前的单据：
                // 基准表导出时尚不存在，但当前快照已含其影响
                latePostings.add(flow);
                latePostingTexts.add("CHANGEDATE=" + changeDate + " " + text(row, "BILLTYPE")
                    + " " + number(row, "QTYCHANGE") + " doc=" + text(row, "DOCNO")
                    + " created=" + createdAt + " product=" + text(row, "M_PRODUCT_ID"));
            }
        }
        Map<InventoryBackCalculator.ProductKey, String> categories =
            resolveCategories(snapshot, flows, snapshotProducts);

        BigDecimal snapshotQty = snapshot.stream().map(InventorySnapshotRow::qty)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal snapshotAmt = snapshot.stream().map(InventorySnapshotRow::amtPriceQty)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        System.out.println("[b2] snapshot rows=" + snapshot.size() + " distinct_ids="
            + snapshotRows.stream().map(r -> text(r, "ID")).distinct().count()
            + " current_qty=" + snapshotQty + " current_amt=" + snapshotAmt.toPlainString());
        System.out.println("[b2] flows rows=" + flows.size()
            + " changedate_ne_billdate_rows=" + dateDivergence
            + " dates=" + flows.stream().map(InventoryFlowRow::changeDate)
                .min(LocalDate::compareTo).orElseThrow() + "~"
            + flows.stream().map(InventoryFlowRow::changeDate)
                .max(LocalDate::compareTo).orElseThrow());
        System.out.println("[b2] BLOCKED inventory_amount: 成本价列未定位（BK1），"
            + "12-15 金额基准 227273.68 本轮不可复算，不推算补零");

        Map<InventoryBackCalculator.ProductKey, BigDecimal> atSnapshot =
            InventoryBackCalculator.inventoryAt(snapshot, flows, SNAPSHOT_DATE);
        Map<InventoryBackCalculator.ProductKey, BigDecimal> atNovEnd =
            InventoryBackCalculator.inventoryAt(snapshot, flows, NOV_END);
        Map<String, BigDecimal> decByCategory =
            InventoryMetricCalculator.closingQtyByCategory(atSnapshot, categories);
        Map<String, BigDecimal> novByCategory =
            InventoryMetricCalculator.closingQtyByCategory(atNovEnd, categories);

        BigDecimal decTotal = decByCategory.values().stream()
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        System.out.println("[b2] L1 " + SNAPSHOT_DATE + " computed=" + decTotal
            + " baseline=" + BASELINE_L1_QTY
            + " diff=" + decTotal.subtract(BASELINE_L1_QTY));
        assertTrue(decTotal.subtract(BASELINE_L1_QTY).abs()
                .compareTo(BigDecimal.valueOf(L1_TOLERANCE)) <= 0,
            "L1 12-15 total out of tolerance: computed=" + decByCategory);

        System.out.println("[b2] --- L2 12-15 per category ---");
        verifyCategories("12-15", BASELINE_L2_DEC_ALL, decByCategory);
        System.out.println("[b2] --- L2 11-30 反算 per category ---");
        verifyCategories("11-30", BASELINE_L2_NOV, novByCategory);

        System.out.println("[b2] 基准导出后补录且 CHANGEDATE<=12-15 的单据（CREATIONDATE > "
            + BASELINE_EXPORT_TIME + "）rows=" + latePostings.size());
        for (String late : latePostingTexts) {
            System.out.println("[b2]   late " + late);
        }
        BigDecimal lateQty = latePostings.stream().map(InventoryFlowRow::qtyChange)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        System.out.println("[b2] latePostings qty=" + lateQty
            + " (L1 diff=" + decTotal.subtract(BASELINE_L1_QTY) + ")");

        // 还原基准导出时点的快照：当前快照含补录影响，去掉补录（快照数量 - 补录 QTYCHANGE）后复算
        Map<InventoryBackCalculator.ProductKey, BigDecimal> adjustedInventory =
            new LinkedHashMap<>(atSnapshot);
        for (InventoryFlowRow late : latePostings) {
            InventoryBackCalculator.ProductKey key = new InventoryBackCalculator.ProductKey(
                late.storeId(), late.productId());
            adjustedInventory.merge(key, late.qtyChange().negate(), BigDecimal::add);
        }
        Map<String, BigDecimal> decAdjusted =
            InventoryMetricCalculator.closingQtyByCategory(adjustedInventory, categories);
        System.out.println("[b2] --- 还原基准导出时点（剔除补录单据），12-15 复算（应零差异） ---");
        boolean exact = true;
        for (Map.Entry<String, BigDecimal> entry : BASELINE_L2_DEC_ALL.entrySet()) {
            BigDecimal actual = decAdjusted.get(entry.getKey());
            boolean match = actual != null && actual.compareTo(entry.getValue()) == 0;
            exact &= match;
            System.out.println("[b2] adjusted 12-15 " + entry.getKey() + " computed=" + actual
                + " baseline=" + entry.getValue() + (match ? " OK" : " DIFF"));
        }
        BigDecimal adjustedTotal = decAdjusted.values().stream()
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        System.out.println("[b2] adjusted 12-15 total computed=" + adjustedTotal
            + " baseline=" + BASELINE_L1_QTY
            + " diff=" + adjustedTotal.subtract(BASELINE_L1_QTY));
        assertEquals(0, lateQty.compareTo(decTotal.subtract(BASELINE_L1_QTY)),
            "late postings should explain the L1 diff");
        assertTrue(exact && adjustedTotal.compareTo(BASELINE_L1_QTY) == 0,
            "剔除基准导出后补录的单据后，12-15 必须与基准零差异");

        System.out.println("[b2] --- sell-through 12 (net retail from baseline, closing computed) ---");
        verifyRates("12", BASELINE_NET_RETAIL_DEC, BASELINE_RATE_DEC, decByCategory);
        System.out.println("[b2] --- sell-through 11 (net retail from baseline, closing back-calculated) ---");
        verifyRates("11", BASELINE_NET_RETAIL_NOV, BASELINE_RATE_NOV, novByCategory);

        System.out.println("[b2] 基准 11 月校验（Dec closing + Dec 净零售 = Nov 基准）：");
        for (Map.Entry<String, BigDecimal> entry : BASELINE_L2_NOV.entrySet()) {
            String cat = entry.getKey();
            BigDecimal derived = BASELINE_L2_DEC_ALL.get(cat)
                .add(BASELINE_NET_RETAIL_DEC.get(cat));
            System.out.println("[b2]   " + cat + " baselineNov=" + entry.getValue()
                + " derivedFromDec=" + derived
                + (derived.compareTo(entry.getValue()) == 0 ? " MATCH" : " DIFF"));
        }
    }

    private void verifyCategories(String label, Map<String, BigDecimal> baseline,
                                  Map<String, BigDecimal> computed) {
        BigDecimal baselineTotal = BigDecimal.ZERO;
        BigDecimal computedTotal = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal> entry : baseline.entrySet()) {
            BigDecimal actual = computed.get(entry.getKey());
            BigDecimal diff = actual == null ? null : actual.subtract(entry.getValue());
            baselineTotal = baselineTotal.add(entry.getValue());
            if (actual != null) {
                computedTotal = computedTotal.add(actual);
            }
            System.out.println("[b2] " + label + " " + entry.getKey()
                + " computed=" + actual + " baseline=" + entry.getValue()
                + " diff=" + diff + (diff != null && diff.signum() == 0 ? " OK" : " DIFF"));
        }
        System.out.println("[b2] " + label + " total computed=" + computedTotal
            + " baseline=" + baselineTotal + " diff=" + computedTotal.subtract(baselineTotal));
        // 12-15 基准与平台在已知口径下仅允许个位数残差（已归因见报告）；11-30 仅观测记录。
        if ("12-15".equals(label)) {
            assertTrue(computedTotal.subtract(baselineTotal).abs()
                    .compareTo(BigDecimal.valueOf(L1_TOLERANCE)) <= 0,
                label + " category total out of tolerance");
        }
    }

    private void verifyRates(String label, Map<String, BigDecimal> netRetail,
                             Map<String, BigDecimal> baselineRate,
                             Map<String, BigDecimal> closing) {
        for (Map.Entry<String, BigDecimal> entry : netRetail.entrySet()) {
            String cat = entry.getKey();
            BigDecimal rate = InventoryMetricCalculator.sellThroughRate(
                entry.getValue(), closing.get(cat));
            BigDecimal diff = rate == null ? null : rate.subtract(baselineRate.get(cat));
            System.out.println("[b2] rate " + label + " " + cat + " computed=" + rate
                + " baseline=" + baselineRate.get(cat) + " diff=" + diff);
            if ("12".equals(label)) {
                assertEquals(0, baselineRate.get(cat).compareTo(rate),
                    "sell-through " + label + " " + cat + " mismatch");
            }
        }
    }

    private Map<InventoryBackCalculator.ProductKey, String> resolveCategories(
        List<InventorySnapshotRow> snapshot, List<InventoryFlowRow> flows,
        Set<String> snapshotProducts) {
        Map<InventoryBackCalculator.ProductKey, String> categories = new HashMap<>();
        for (InventorySnapshotRow row : snapshot) {
            if (row.category() != null) {
                categories.put(new InventoryBackCalculator.ProductKey(row.storeId(), row.productId()),
                    row.category());
            }
        }
        List<String> missing = flows.stream()
            .map(InventoryFlowRow::productId)
            .filter(id -> !snapshotProducts.contains(id))
            .distinct()
            .toList();
        if (missing.isEmpty()) {
            return categories;
        }
        System.out.println("[b2] flow-only products (sold out / not in view)=" + missing.size());
        List<Map<String, Object>> rows = pullAll(PRODUCT_TABLE, List.of("ID", "M_DIM4_ID"),
            BosQueryExpression.build(Map.of("ID", missing), PRODUCT_TABLE, Map.of("ID", "ID")));
        Map<String, String> productCategory = new HashMap<>();
        for (Map<String, Object> row : rows) {
            String dim4 = textOrNull(row, "M_DIM4_ID");
            if (dim4 != null) {
                productCategory.put(text(row, "ID"), dim4);
            }
        }
        int unresolved = 0;
        for (String id : missing) {
            String category = productCategory.get(id);
            if (category != null) {
                categories.put(new InventoryBackCalculator.ProductKey(STORE_ID, id), category);
            } else {
                unresolved++;
            }
        }
        System.out.println("[b2] flow-only products category resolved="
            + (missing.size() - unresolved) + " unresolved=" + unresolved);
        return categories;
    }

    private void assertUniqueIds(String label, List<Map<String, Object>> rows) {
        Set<String> ids = new HashSet<>();
        int duplicates = 0;
        for (Map<String, Object> row : rows) {
            if (!ids.add(text(row, "ID"))) {
                duplicates++;
            }
        }
        assertTrue(duplicates == 0, label + " has duplicate IDs: " + duplicates);
    }

    /**
     * 分页拉全：显式 orderby ID 升序（Bos 无排序时分页顺序不稳定，会重复/漏行），
     * start 0 基由连接器处理；页间大间隔（BK2 服务端限流严于客户端 240/min）。
     */
    private List<Map<String, Object>> pullAll(String table, List<String> columns,
                                              Map<String, Object> expression) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int start = 0;
        int count = -1;
        while (true) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("table", table);
            params.put("columns", columns);
            if (expression != null) {
                params.put("params", expression);
            }
            params.put("orderby", List.of(Map.of("column", "ID", "asc", true)));
            BosConnector.BosPageResult page = connector.queryPage(
                new BosConnector.BosQuery(params), start, PAGE_RANGE);
            if (count < 0) {
                count = page.totalRows();
            }
            rows.addAll(page.rows());
            if (page.rows().isEmpty() || rows.size() >= page.totalRows()) {
                break;
            }
            start += page.rows().size();
            if (PAGE_SLEEP_MS > 0) {
                try {
                    Thread.sleep(PAGE_SLEEP_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("page sleep interrupted", e);
                }
            }
        }
        System.out.println("[b2] pull " + table + " rows=" + rows.size() + " count=" + count);
        assertEquals(count, rows.size(), table + " 分页拉取行数与 count 不一致");
        return rows;
    }

    private static String text(Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static String textOrNull(Map<String, Object> row, String key) {
        String value = text(row, key);
        return value.isEmpty() || "null".equals(value) ? null : value;
    }

    private static BigDecimal number(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(String.valueOf(value).trim());
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("missing environment variable " + name);
        }
        return value;
    }
}
