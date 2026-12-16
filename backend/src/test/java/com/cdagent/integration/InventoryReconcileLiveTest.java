package com.cdagent.integration;

import com.cdagent.aggregate.AggregationEngine;
import com.cdagent.aggregate.AggregationRequest;
import com.cdagent.aggregate.AggregationResult;
import com.cdagent.aggregate.InventorySource;
import com.cdagent.erp.bos.BosConnector;
import com.cdagent.erp.bos.BosQueryExpression;
import com.cdagent.inventory.InventoryBackCalculator;
import com.cdagent.inventory.InventoryFlowRow;
import com.cdagent.inventory.InventoryMetricCalculator;
import com.cdagent.inventory.InventorySnapshotRow;
import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;
import com.cdagent.toolgateway.ToolContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * B2 库存指标真实对账（环境变量门控）：V_FA_V_STORAGE1 当前快照 + FA_STORAGE_FTP 流水反算，
 * 与客户基准《B2-基准报表模板_v1.xlsx》（快照 2026-12-15）对比并输出逐项差异。
 *
 * <p>需要 BOS_BASE_URL、BOS_APPKEY、BOS_APPSECRET（Bos 要求密码 MD5）、BOS_ENVELOPE（默认 v08）；
 * 可选 BOS_PAGE_SLEEP_MS（默认 10000，规避服务端限流 BK2）。全部查询带 orderby ID 升序，
 * 保证分页稳定。库存金额按《经销商商品成本》FA_PRODUCT_CUSCOST.PERCOST（经销商取店仓档案
 * C_V_RESTORE.C_CUSTOMER_ID）计算，缺成本时按 Q4 取款号 M_PRODUCT.PRECOST（预估成本）兜底，
 * 两者皆无则明确标注缺失、不补零。</p>
 *
 * <p>已归因的基准差异（详见 docs/s2/B2/B2-对账报告.md）：12-15 合计平台 9741 vs 基准 9736（+5），
 * 为基准导出（2026-12-16 07:25）后补录的 5 笔销售入库单（CHANGEDATE 回填 12-13/12-15）；剔除后
 * L1 数量与 10 大类 L2 数量、金额均与基准零差异。11-30 基准值为「12 月期末 + 12 月净零售」推算，
 * 不是流水反算值，owner 已确认以平台反算值为准（2026-12-16）。</p>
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
    private static final BigDecimal BASELINE_L1_AMT = new BigDecimal("227273.68");
    /** 基准《库存明细》按大类汇总的金额（L2 金额基准；与 L1 合计 227273.68 自洽）。 */
    private static final Map<String, BigDecimal> BASELINE_L2_AMT = Map.ofEntries(
        Map.entry("3101", new BigDecimal("124945.69")), Map.entry("3166", new BigDecimal("37035.95")),
        Map.entry("3167", new BigDecimal("12708.00")), Map.entry("3168", new BigDecimal("7775.00")),
        Map.entry("3169", new BigDecimal("12092.20")), Map.entry("3252", new BigDecimal("13398.00")),
        Map.entry("3485", new BigDecimal("1038.93")), Map.entry("3509", new BigDecimal("784.00")),
        Map.entry("3510", new BigDecimal("9396.27")), Map.entry("3511", new BigDecimal("8099.64")));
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
                "M_PRODUCTALIAS_ID", "QTYCHANGE", "BILLTYPE", "DOCTYPE", "DOCNO"),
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
                text(row, "M_PRODUCT_ID"), text(row, "M_PRODUCTALIAS_ID"), number(row, "QTYCHANGE"));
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
        // 经销商（店仓档案）→《经销商商品成本》单品成本 PERCOST；缺成本时用款号预估成本 PRECOST 兜底（Q4）
        List<Map<String, Object>> storeRows = pullAll("C_V_RESTORE",
            List.of("ID", "CODE", "NAME", "C_CUSTOMER_ID"),
            BosQueryExpression.leaf("ID", STORE_ID));
        assertEquals(1, storeRows.size(), "门店 347 的店仓档案应唯一");
        String dealerId = text(storeRows.get(0), "C_CUSTOMER_ID");
        assertTrue(!dealerId.isEmpty(), "店仓档案缺少经销商 C_CUSTOMER_ID");
        System.out.println("[b2] store=" + text(storeRows.get(0), "CODE")
            + " dealer_id=" + dealerId);

        List<Map<String, Object>> costRows = pullAll("FA_PRODUCT_CUSCOST",
            List.of("ID", "M_PRODUCT_ID", "C_CUSTOMER_ID", "PERCOST", "ISACTIVE"),
            BosQueryExpression.leaf("C_CUSTOMER_ID", dealerId));
        Map<String, BigDecimal> dealerCost = new HashMap<>();
        int inactiveCostRows = 0;
        for (Map<String, Object> row : costRows) {
            if (!"是".equals(text(row, "ISACTIVE"))) {
                inactiveCostRows++;
                continue;
            }
            BigDecimal cost = numberOrNull(row, "PERCOST");
            if (cost != null) {
                dealerCost.put(text(row, "M_PRODUCT_ID"), cost);
            }
        }
        System.out.println("[b2] dealer costs rows=" + costRows.size()
            + " usable=" + dealerCost.size() + " inactive=" + inactiveCostRows);

        Set<String> allProducts = new java.util.TreeSet<>(snapshotProducts);
        flows.stream().map(InventoryFlowRow::productId).forEach(allProducts::add);
        List<String> lookupIds = allProducts.stream()
            .filter(id -> !snapshotProducts.contains(id) || !dealerCost.containsKey(id))
            .sorted()
            .toList();
        ProductInfo productInfo = loadProductInfo(lookupIds);

        Map<InventoryBackCalculator.ProductKey, String> categories = new HashMap<>();
        for (InventorySnapshotRow row : snapshot) {
            if (row.category() != null) {
                categories.put(new InventoryBackCalculator.ProductKey(row.storeId(), row.productId()),
                    row.category());
            }
        }
        Map<InventoryBackCalculator.ProductKey, BigDecimal> unitCosts = new HashMap<>();
        int percostProducts = 0;
        int precostFallbackProducts = 0;
        int missingCostProducts = 0;
        for (String productId : allProducts) {
            InventoryBackCalculator.ProductKey key =
                new InventoryBackCalculator.ProductKey(STORE_ID, productId);
            if (!categories.containsKey(key) && productInfo.categories().containsKey(productId)) {
                categories.put(key, productInfo.categories().get(productId));
            }
            if (dealerCost.containsKey(productId)) {
                unitCosts.put(key, dealerCost.get(productId));
                percostProducts++;
            } else if (productInfo.precost().containsKey(productId)) {
                unitCosts.put(key, productInfo.precost().get(productId));
                precostFallbackProducts++;
            } else {
                missingCostProducts++;
            }
        }
        System.out.println("[b2] products=" + allProducts.size() + " lookup=" + lookupIds.size()
            + " cost_source percost=" + percostProducts + " precost_fallback="
            + precostFallbackProducts + " missing=" + missingCostProducts);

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

        // 库存金额按条码（alias）粒度逐行「数量 × 成本单价」保留 2 位后汇总（与基准《库存明细》同口径）
        Map<InventoryBackCalculator.AliasKey, BigDecimal> aliasInventory =
            InventoryBackCalculator.inventoryAtAliasLevel(snapshot, flows, SNAPSHOT_DATE);
        // 还原基准导出时点的条码库存：去掉补录单据的影响（补录单据的条码可能当前视图无行，需并入键集合）
        Map<InventoryBackCalculator.AliasKey, BigDecimal> adjustedAliasInventory =
            new LinkedHashMap<>(aliasInventory);
        Set<InventoryBackCalculator.AliasKey> aliasKeys = new HashSet<>(aliasInventory.keySet());
        for (InventoryFlowRow late : latePostings) {
            InventoryBackCalculator.AliasKey key = new InventoryBackCalculator.AliasKey(
                late.storeId(), late.productId(), late.aliasId());
            adjustedAliasInventory.merge(key, late.qtyChange().negate(), BigDecimal::add);
            aliasKeys.add(key);
        }
        Map<InventoryBackCalculator.AliasKey, BigDecimal> aliasUnitCosts = new HashMap<>();
        Map<InventoryBackCalculator.AliasKey, String> aliasCategories = new HashMap<>();
        for (InventoryBackCalculator.AliasKey aliasKey : aliasKeys) {
            InventoryBackCalculator.ProductKey productKey = new InventoryBackCalculator.ProductKey(
                aliasKey.storeId(), aliasKey.productId());
            if (unitCosts.containsKey(productKey)) {
                aliasUnitCosts.put(aliasKey, unitCosts.get(productKey));
            }
            if (categories.containsKey(productKey)) {
                aliasCategories.put(aliasKey, categories.get(productKey));
            }
        }
        InventoryMetricCalculator.AmountResult<InventoryBackCalculator.AliasKey> amount =
            InventoryMetricCalculator.closingAmountByCategory(aliasInventory, aliasUnitCosts, aliasCategories);
        assertTrue(amount.missingCosts().isEmpty(),
            "存在成本缺失（PERCOST 与 PRECOST 均无），不得补零: " + amount.missingCosts());
        BigDecimal amountTotal = amount.amountByCategory().values().stream()
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        System.out.println("[b2] L1 " + SNAPSHOT_DATE + " amount computed=" + amountTotal
            + " baseline=" + BASELINE_L1_AMT
            + " diff=" + amountTotal.subtract(BASELINE_L1_AMT));
        System.out.println("[b2] --- L2 12-15 金额 per category ---");
        verifyAmountCategories("12-15 金额", BASELINE_L2_AMT, amount.amountByCategory());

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

        InventoryMetricCalculator.AmountResult<InventoryBackCalculator.AliasKey> adjustedAmount =
            InventoryMetricCalculator.closingAmountByCategory(
                adjustedAliasInventory, aliasUnitCosts, aliasCategories);
        assertTrue(adjustedAmount.missingCosts().isEmpty(), "调整后库存金额仍有成本缺失");
        boolean amountExact = true;
        for (Map.Entry<String, BigDecimal> entry : BASELINE_L2_AMT.entrySet()) {
            BigDecimal actual = adjustedAmount.amountByCategory().get(entry.getKey());
            boolean match = actual != null && actual.compareTo(entry.getValue()) == 0;
            amountExact &= match;
            System.out.println("[b2] adjusted 12-15 金额 " + entry.getKey() + " computed=" + actual
                + " baseline=" + entry.getValue() + (match ? " OK" : " DIFF"));
        }
        BigDecimal adjustedAmountTotal = adjustedAmount.amountByCategory().values().stream()
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        System.out.println("[b2] adjusted 12-15 金额 total computed=" + adjustedAmountTotal
            + " baseline=" + BASELINE_L1_AMT
            + " diff=" + adjustedAmountTotal.subtract(BASELINE_L1_AMT));
        assertTrue(amountExact && adjustedAmountTotal.compareTo(BASELINE_L1_AMT) == 0,
            "剔除基准导出后补录的单据后，12-15 金额必须与基准零差异");

        // 在线汇总链路（AggregationEngine + MetricCalculator）经 InventorySource 复算，
        // 结果必须与直接调用 InventoryBackCalculator / InventoryMetricCalculator 完全一致
        verifyOnlineAggregation(snapshot, flows, categories, unitCosts,
            decByCategory, amount.amountByCategory());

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

    /**
     * 在线汇总链路复算：请求 2026-12-01~2026-12-15、范围门店 347 × 全部大类，
     * 按 S2-B2-v1 指标精度输出期末库存数量与库存金额，必须与直接计算逐组一致。
     */
    private void verifyOnlineAggregation(List<InventorySnapshotRow> snapshot,
                                         List<InventoryFlowRow> flows,
                                         Map<InventoryBackCalculator.ProductKey, String> categories,
                                         Map<InventoryBackCalculator.ProductKey, BigDecimal> unitCosts,
                                         Map<String, BigDecimal> directQty,
                                         Map<String, BigDecimal> directAmount) {
        UUID tenant = UUID.fromString("11111111-1111-1111-1111-111111111111");
        Instant now = Instant.now();
        ScopeContext scope = new ScopeContext(tenant, UUID.randomUUID(), List.of(STORE_ID),
            new ArrayList<>(new HashSet<>(categories.values())), Map.of(),
            now, now.plusSeconds(3600), "b2-online-live");
        ToolContext context = new ToolContext(tenant, scope.userId(), Set.of("analyst"), scope,
            "b2-online-live");
        List<MetricDefinition> metrics = List.of(
            liveMetric(tenant, "closing_inventory_qty", "期末库存数量", "quantity", 0),
            liveMetric(tenant, "inventory_amount", "库存金额", "amount", 2));
        AggregationRequest request = new AggregationRequest(context, VIEW_TABLE, metrics,
            LocalDate.of(2026, 12, 1), SNAPSHOT_DATE);
        InventorySource inventory = req -> InventorySource.InventoryBatch.fixed(
            snapshot, flows, categories, unitCosts);

        AggregationResult result = new AggregationEngine().aggregate(request, null, inventory);

        BigDecimal totalQty = result.total().metrics().get("closing_inventory_qty");
        BigDecimal totalAmount = result.total().metrics().get("inventory_amount");
        BigDecimal directQtyTotal = directQty.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal directAmountTotal = directAmount.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, directQtyTotal.compareTo(totalQty),
            "online closing_inventory_qty total mismatch: " + totalQty);
        assertEquals(0, directAmountTotal.compareTo(totalAmount),
            "online inventory_amount total mismatch: " + totalAmount);
        assertEquals(directQty.size(), result.groups().size(), "online group count mismatch");
        for (Map.Entry<String, BigDecimal> entry : directQty.entrySet()) {
            String category = entry.getKey();
            AggregationResult.Group group = result.groups().stream()
                .filter(candidate -> category.equals(candidate.dimensions().get("category")))
                .findFirst().orElseThrow(() -> new AssertionError("missing online group " + category));
            assertEquals(0, entry.getValue().compareTo(group.metrics().get("closing_inventory_qty")),
                "online closing_inventory_qty mismatch at " + category);
            assertEquals(0, directAmount.get(category)
                    .compareTo(group.metrics().get("inventory_amount")),
                "online inventory_amount mismatch at " + category);
        }
        assertTrue(result.warnings().stream().noneMatch(warning -> warning.contains("成本缺失")),
            "online inventory amount has missing costs: " + result.warnings());
        System.out.println("[b2] online engine groups=" + result.groups().size()
            + " closing_inventory_qty=" + totalQty.toPlainString()
            + " inventory_amount=" + totalAmount.toPlainString()
            + " rows=" + result.total().rows()
            + " source_rows=" + result.sourceRows());
    }

    private static MetricDefinition liveMetric(UUID tenant, String code, String name,
                                               String unit, int precision) {
        return new MetricDefinition(UUID.randomUUID(), tenant, code, name, List.of(), "S2-B2-v1",
            "S2-B2-v1", Map.of(), List.of("store", "category"), List.of(), List.of(), unit,
            precision, "amount".equals(unit) ? "CNY" : null, "GB", "S2-B2-v1",
            LocalDate.of(2026, 12, 1), "已对账", "b2 online live");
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

    private void verifyAmountCategories(String label, Map<String, BigDecimal> baseline,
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
            System.out.println("[b2] " + label + " " + entry.getKey() + " computed=" + actual
                + " baseline=" + entry.getValue() + " diff=" + diff
                + (diff != null && diff.signum() == 0 ? " OK" : " DIFF"));
        }
        System.out.println("[b2] " + label + " total computed=" + computedTotal
            + " baseline=" + baselineTotal + " diff=" + computedTotal.subtract(baselineTotal));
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

    private record ProductInfo(Map<String, String> categories, Map<String, BigDecimal> precost) {
    }

    /**
     * 商品档案补齐：流水独有（视图无行，如已售罄）商品的大类与款号预估成本 PRECOST，
     * 以及经销商成本表中缺行的商品的 M_DIM4_ID / PRECOST。
     */
    private ProductInfo loadProductInfo(List<String> ids) {
        Map<String, String> categories = new HashMap<>();
        Map<String, BigDecimal> precost = new HashMap<>();
        if (ids.isEmpty()) {
            return new ProductInfo(categories, precost);
        }
        List<Map<String, Object>> rows = pullAll(PRODUCT_TABLE, List.of("ID", "M_DIM4_ID", "PRECOST"),
            BosQueryExpression.build(Map.of("ID", ids), PRODUCT_TABLE, Map.of("ID", "ID")));
        int missingCategory = 0;
        int missingPrecost = 0;
        for (Map<String, Object> row : rows) {
            String id = text(row, "ID");
            String dim4 = textOrNull(row, "M_DIM4_ID");
            if (dim4 != null) {
                categories.put(id, dim4);
            } else {
                missingCategory++;
            }
            BigDecimal cost = numberOrNull(row, "PRECOST");
            if (cost != null) {
                precost.put(id, cost);
            } else {
                missingPrecost++;
            }
        }
        System.out.println("[b2] M_PRODUCT lookup rows=" + rows.size()
            + " missing_category=" + missingCategory + " missing_precost=" + missingPrecost);
        return new ProductInfo(categories, precost);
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

    private static BigDecimal numberOrNull(Map<String, Object> row, String key) {
        String value = text(row, key);
        if (value.isEmpty() || "null".equals(value)) {
            return null;
        }
        return new BigDecimal(value);
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("missing environment variable " + name);
        }
        return value;
    }
}
