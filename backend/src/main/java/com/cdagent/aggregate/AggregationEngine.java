package com.cdagent.aggregate;

import com.cdagent.guard.QueryLimits;
import com.cdagent.inventory.InventoryBackCalculator;
import com.cdagent.inventory.InventoryBackCalculator.AliasKey;
import com.cdagent.inventory.InventoryBackCalculator.ProductKey;
import com.cdagent.inventory.InventoryFlowRow;
import com.cdagent.inventory.InventoryMetricCalculator;
import com.cdagent.inventory.InventorySnapshotRow;
import com.cdagent.metric.MetricDefinition;
import com.cdagent.scope.ScopeContext;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 本地汇总引擎：明细行 → 规范化 → 范围二次过滤 → 口径过滤 → 分组 → 指标计算 → 校验 → 输出。
 *
 * 约束：
 * - 空范围 = 无数据，直接返回 0 行，不请求来源；
 * - 范围以服务端会话为准，即使来源返回范围外明细也必须二次过滤；
 * - 业务数字只来自明细与确定性计算，空值/异常值记入 invalidRows 并告警，不推算补全；
 * - 合计必须等于分组之和，校验失败直接阻断，不输出可疑结果。
 *
 * 库存 3 指标（S2-B2-v1）通过 {@link InventorySource} 接入同一分组与校验链路：
 * 期末时点取请求的 {@code to}（必须明确给出）；按 CHANGEDATE 流水反算；
 * 库存金额按条码行逐行保留 2 位后汇总，成本缺失不补零、输出告警且金额为空；
 * 售罄率分子取同一时间窗口内的净零售数量。
 */
public final class AggregationEngine {

    private static final Comparator<GroupKey> GROUP_ORDER =
        Comparator.comparing(GroupKey::store).thenComparing(GroupKey::category);

    private final RowNormalizer normalizer = new RowNormalizer();
    private final QueryLimits limits;

    public AggregationEngine() {
        this(null);
    }

    /**
     * 传入护栏后按行数/字节上限截断输入，并在结果中标记 truncated；null 表示不施加本地护栏。
     */
    public AggregationEngine(QueryLimits limits) {
        this.limits = limits;
    }

    /**
     * 零售明细汇总入口；请求含库存类指标时会拒绝（需要提供库存来源）。
     */
    public AggregationResult aggregate(AggregationRequest request, ErpRowSource source) {
        return aggregate(request, source, null);
    }

    /**
     * 支持零售指标、库存指标或二者混合的汇总入口。
     * 仅库存指标时 source 可为 null；涉及零售指标（含售罄率分子）时必须提供 source。
     */
    public AggregationResult aggregate(AggregationRequest request, ErpRowSource source,
                                       InventorySource inventorySource) {
        Objects.requireNonNull(request, "request");
        MetricCalculator.requireSupported(request.metrics());

        String unsupportedRetail = firstMetric(request, true);
        String unsupportedInventory = firstMetric(request, false);
        if (unsupportedInventory != null && inventorySource == null) {
            throw new IllegalArgumentException(
                "指标 " + unsupportedInventory + " 需要库存数据来源（快照 + 流水 + 成本）");
        }
        if (unsupportedInventory != null && request.to() == null) {
            throw new IllegalArgumentException(
                "库存指标 " + unsupportedInventory + " 需要明确的期末日期（to）");
        }
        if (unsupportedRetail != null && source == null) {
            throw new IllegalArgumentException("指标 " + unsupportedRetail + " 需要零售明细来源");
        }

        long begin = System.nanoTime();
        ScopeContext scope = request.scope();
        if (scope.stores().isEmpty() || scope.categories().isEmpty()) {
            return empty(request, begin);
        }

        ErpRowSource.RowBatch batch = null;
        boolean sourceTruncated = false;
        boolean sourcePartial = false;
        String sourceReason = "";
        OffsetDateTime dataTime = null;
        Map<GroupKey, Accumulator> grouped = new TreeMap<>(GROUP_ORDER);
        Accumulator totalAccumulator = new Accumulator();

        int invalidRows = 0;
        int dateFilteredRows = 0;
        int scopeFilteredRows = 0;
        int caliberFilteredRows = 0;
        int returnRows = 0;
        boolean guardTruncated = false;
        String guardReason = "";
        int processedRows = 0;
        long processedBytes = 0;

        if (unsupportedRetail != null) {
            batch = source.load(request);
            dataTime = batch.dataTime();
            sourceTruncated = batch.truncated();
            sourcePartial = batch.partial();
            sourceReason = batch.reason();
            for (Map<String, Object> raw : batch.rows()) {
                if (limits != null) {
                    long rowBytes = QueryLimits.estimateBytes(raw);
                    if (processedRows >= limits.maxRows()) {
                        guardTruncated = true;
                        guardReason = "row_limit_exceeded";
                        break;
                    }
                    if (processedBytes + rowBytes > limits.maxBytes()) {
                        guardTruncated = true;
                        guardReason = "byte_limit_exceeded";
                        break;
                    }
                    processedBytes += rowBytes;
                }
                processedRows++;
                RowNormalizer.Outcome outcome = normalizer.normalize(raw);
                if (!outcome.valid()) {
                    invalidRows++;
                    continue;
                }
                RowNormalizer.NormalizedRow row = outcome.row();
                if (outOfDateRange(row, request)) {
                    dateFilteredRows++;
                    continue;
                }
                if (!scope.stores().contains(row.store()) || !scope.categories().contains(row.category())) {
                    scopeFilteredRows++;
                    continue;
                }
                if (!row.active() || (row.type() != 1 && row.type() != 2)) {
                    caliberFilteredRows++;
                    continue;
                }
                grouped.computeIfAbsent(new GroupKey(row.store(), row.category()), key -> new Accumulator())
                    .add(row);
                totalAccumulator.add(row);
                if (row.type() == 2) {
                    returnRows++;
                }
            }
        }

        InventoryTotals inventory = InventoryTotals.empty();
        if (unsupportedInventory != null) {
            InventorySource.InventoryBatch inventoryBatch = inventorySource.load(request);
            dataTime = latest(dataTime, inventoryBatch.dataTime());
            sourceTruncated |= inventoryBatch.truncated();
            sourcePartial |= inventoryBatch.partial();
            if (!inventoryBatch.reason().isBlank()) {
                sourceReason = sourceReason.isBlank()
                    ? inventoryBatch.reason() : sourceReason + ";" + inventoryBatch.reason();
            }
            InventoryScopeOutcome scoped = scopeInventory(inventoryBatch, request, scope);
            invalidRows += scoped.invalidRows();
            scopeFilteredRows += scoped.scopeFilteredRows();
            inventory = computeInventory(scoped, inventoryBatch, request.to());
        }

        List<AggregationResult.Group> groups = new ArrayList<>();
        List<MetricCalculator.Totals> groupTotals = new ArrayList<>();
        int includedRows = 0;

        Set<GroupKey> groupKeys = new TreeSet<>(GROUP_ORDER);
        groupKeys.addAll(grouped.keySet());
        groupKeys.addAll(inventory.closingQtyByGroup.keySet());
        groupKeys.addAll(inventory.closingAmountByGroup.keySet());
        groupKeys.addAll(inventory.missingCostByGroup.keySet());

        for (GroupKey key : groupKeys) {
            Accumulator accumulator = grouped.get(key);
            if (accumulator != null) {
                includedRows += accumulator.rows();
            }
            MetricCalculator.Totals totals = combine(accumulator, key, inventory);
            groupTotals.add(totals);

            Map<String, String> dimensions = new LinkedHashMap<>();
            dimensions.put("store", key.store());
            dimensions.put("category", key.category());
            groups.add(new AggregationResult.Group(dimensions,
                computeMetrics(request.metrics(), totals), accumulator == null ? 0 : accumulator.rows()));
        }

        MetricCalculator.Totals total = combineTotal(totalAccumulator, inventory);
        validate(groupTotals, total, includedRows, totalAccumulator.rows(),
            unsupportedInventory != null);

        List<String> warnings = new ArrayList<>();
        if (invalidRows > 0) {
            warnings.add("排除 " + invalidRows + " 行异常明细（字段缺失或非法数值），未推算补全");
        }
        if (returnRows > 0) {
            warnings.add("含 " + returnRows + " 行退货：零售数量/金额按口径扣减，吊牌金额按登记公式原样求和（符号待客户确认）");
        }
        if (batch != null && batch.truncated()) {
            warnings.add("来源结果被截断，汇总非全量");
        }
        if (batch != null && batch.partial()) {
            warnings.add("来源存在部分失败（" + batch.reason() + "），汇总不完整");
        }
        if (inventory.truncated) {
            warnings.add("库存来源被截断，汇总非全量");
        }
        if (inventory.partial) {
            warnings.add("库存来源存在部分失败（" + inventory.reason + "），汇总不完整");
        }
        if (guardTruncated) {
            warnings.add("达到护栏上限（" + guardReason + "），仅处理前 " + processedRows + " 行，汇总非全量");
        }
        if (inventory.missingCosts > 0) {
            warnings.add("库存成本缺失 " + inventory.missingCosts + " 个条码行，库存金额未输出（不补零）");
        }
        if (includedRows == 0 && groups.isEmpty()) {
            warnings.add("无符合范围与口径的明细");
        }

        boolean truncated = sourceTruncated || guardTruncated;
        long durationMs = (System.nanoTime() - begin) / 1_000_000;
        return new AggregationResult(
            request.table(),
            groups,
            new AggregationResult.Group(Map.of("store", "ALL", "category", "ALL"),
                computeMetrics(request.metrics(), total), includedRows),
            batch == null ? 0 : batch.rows().size(),
            includedRows,
            invalidRows,
            dateFilteredRows,
            scopeFilteredRows,
            caliberFilteredRows,
            request.metricVersion(),
            dataTime == null ? OffsetDateTime.now() : dataTime,
            snapshot(scope),
            truncated,
            sourcePartial,
            warnings,
            durationMs);
    }

    private static String firstMetric(AggregationRequest request, boolean retail) {
        for (MetricDefinition metric : request.metrics()) {
            boolean requiresRetail = MetricCalculator.requiresRetail(metric.code());
            boolean requiresInventory = MetricCalculator.requiresInventory(metric.code());
            if (retail && requiresRetail) {
                return metric.code();
            }
            if (!retail && requiresInventory) {
                return metric.code();
            }
        }
        return null;
    }

    private static OffsetDateTime latest(OffsetDateTime left, OffsetDateTime right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return right.isAfter(left) ? right : left;
    }

    private static AggregationResult empty(AggregationRequest request, long begin) {
        MetricCalculator.Totals zero = MetricCalculator.Totals.zero();
        return new AggregationResult(
            request.table(),
            List.of(),
            new AggregationResult.Group(Map.of("store", "ALL", "category", "ALL"),
                computeMetrics(request.metrics(), zero), 0),
            0,
            0,
            0,
            0,
            0,
            0,
            request.metricVersion(),
            OffsetDateTime.now(),
            snapshot(request.scope()),
            false,
            false,
            List.of("空范围：无数据，未请求 ERP"),
            (System.nanoTime() - begin) / 1_000_000);
    }

    private static Map<String, BigDecimal> computeMetrics(List<MetricDefinition> metrics,
                                                          MetricCalculator.Totals totals) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        for (MetricDefinition metric : metrics) {
            values.put(metric.code(), MetricCalculator.compute(metric, totals));
        }
        return values;
    }

    private static AggregationResult.ScopeSnapshot snapshot(ScopeContext scope) {
        return new AggregationResult.ScopeSnapshot(scope.stores(), scope.categories());
    }

    private static boolean outOfDateRange(RowNormalizer.NormalizedRow row, AggregationRequest request) {
        return (request.from() != null && row.businessDate().isBefore(request.from()))
            || (request.to() != null && row.businessDate().isAfter(request.to()));
    }

    /**
     * 库存来源按范围二次过滤：门店与品类必须同时命中会话范围；品类缺失的行无法裁决，按异常行排除（失败关闭）。
     */
    private static InventoryScopeOutcome scopeInventory(InventorySource.InventoryBatch batch,
                                                        AggregationRequest request, ScopeContext scope) {
        Map<ProductKey, String> categories = new LinkedHashMap<>(batch.categories());
        for (InventorySnapshotRow row : batch.snapshot()) {
            if (row.category() != null && !row.category().isBlank()) {
                categories.putIfAbsent(new ProductKey(row.storeId(), row.productId()), row.category());
            }
        }
        List<InventorySnapshotRow> scopedSnapshot = new ArrayList<>();
        int invalid = 0;
        int scopeFiltered = 0;
        for (InventorySnapshotRow row : batch.snapshot()) {
            String category = categories.get(new ProductKey(row.storeId(), row.productId()));
            if (category == null || category.isBlank()) {
                invalid++;
                continue;
            }
            if (!scope.stores().contains(row.storeId()) || !scope.categories().contains(category)) {
                scopeFiltered++;
                continue;
            }
            scopedSnapshot.add(row);
        }
        List<InventoryFlowRow> scopedFlows = new ArrayList<>();
        for (InventoryFlowRow flow : batch.flows()) {
            String category = categories.get(new ProductKey(flow.storeId(), flow.productId()));
            if (category == null || category.isBlank()) {
                invalid++;
                continue;
            }
            if (!scope.stores().contains(flow.storeId()) || !scope.categories().contains(category)) {
                scopeFiltered++;
                continue;
            }
            scopedFlows.add(flow);
        }
        return new InventoryScopeOutcome(scopedSnapshot, scopedFlows, categories, invalid, scopeFiltered);
    }

    /**
     * 库存反算与按大类/门店分组的金额计算：键取快照与流水并集，按 CHANGEDATE 反算；
     * 金额按条码行逐行保留 2 位后汇总，缺成本的条码行计入 missingCosts 且不补零。
     */
    private static InventoryTotals computeInventory(InventoryScopeOutcome scoped,
                                                    InventorySource.InventoryBatch batch,
                                                    java.time.LocalDate asOf) {
        Map<ProductKey, BigDecimal> productInventory =
            InventoryBackCalculator.inventoryAt(scoped.snapshot(), scoped.flows(), asOf);
        Map<AliasKey, BigDecimal> aliasInventory =
            InventoryBackCalculator.inventoryAtAliasLevel(scoped.snapshot(), scoped.flows(), asOf);

        Map<AliasKey, BigDecimal> aliasUnitCosts = new HashMap<>();
        Map<AliasKey, String> aliasCategories = new HashMap<>();
        for (AliasKey aliasKey : aliasInventory.keySet()) {
            ProductKey productKey = new ProductKey(aliasKey.storeId(), aliasKey.productId());
            String category = scoped.categories().get(productKey);
            if (category != null) {
                aliasCategories.put(aliasKey, category);
            }
            BigDecimal unitCost = batch.unitCosts().get(productKey);
            if (unitCost != null) {
                aliasUnitCosts.put(aliasKey, unitCost);
            }
        }

        Map<GroupKey, BigDecimal> closingQtyByGroup = new TreeMap<>(GROUP_ORDER);
        BigDecimal totalClosingQty = BigDecimal.ZERO;
        for (Map.Entry<ProductKey, BigDecimal> entry : productInventory.entrySet()) {
            String category = scoped.categories().get(entry.getKey());
            if (category == null) {
                continue;
            }
            closingQtyByGroup.merge(new GroupKey(entry.getKey().storeId(), category),
                entry.getValue(), BigDecimal::add);
            totalClosingQty = totalClosingQty.add(entry.getValue());
        }

        Map<String, Map<AliasKey, BigDecimal>> aliasByStore = new LinkedHashMap<>();
        for (Map.Entry<AliasKey, BigDecimal> entry : aliasInventory.entrySet()) {
            aliasByStore.computeIfAbsent(entry.getKey().storeId(), key -> new LinkedHashMap<>())
                .put(entry.getKey(), entry.getValue());
        }
        Map<GroupKey, BigDecimal> closingAmountByGroup = new TreeMap<>(GROUP_ORDER);
        Map<GroupKey, Integer> missingCostByGroup = new HashMap<>();
        for (Map.Entry<String, Map<AliasKey, BigDecimal>> store : aliasByStore.entrySet()) {
            InventoryMetricCalculator.AmountResult<AliasKey> amount =
                InventoryMetricCalculator.closingAmountByCategory(
                    store.getValue(), aliasUnitCosts, aliasCategories);
            amount.amountByCategory().forEach((category, value) ->
                closingAmountByGroup.merge(new GroupKey(store.getKey(), category), value, BigDecimal::add));
            for (AliasKey missing : amount.missingCosts()) {
                String category = aliasCategories.get(missing);
                if (category != null) {
                    missingCostByGroup.merge(new GroupKey(store.getKey(), category), 1, Integer::sum);
                }
            }
        }

        InventoryMetricCalculator.AmountResult<AliasKey> totalAmount =
            InventoryMetricCalculator.closingAmountByCategory(
                aliasInventory, aliasUnitCosts, aliasCategories);
        BigDecimal totalClosingAmount = totalAmount.missingCosts().isEmpty()
            ? totalAmount.amountByCategory().values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
            : null;

        return new InventoryTotals(closingQtyByGroup, closingAmountByGroup, missingCostByGroup,
            totalClosingQty, totalClosingAmount, totalAmount.missingCosts().size(),
            batch.truncated(), batch.partial(), batch.reason());
    }

    private static MetricCalculator.Totals combine(Accumulator accumulator, GroupKey key,
                                                   InventoryTotals inventory) {
        MetricCalculator.Totals retail = accumulator == null
            ? MetricCalculator.Totals.zero() : accumulator.totals();
        BigDecimal closingQty = inventory.closingQtyByGroup.getOrDefault(key, BigDecimal.ZERO);
        BigDecimal closingAmount;
        if (inventory.missingCostByGroup.getOrDefault(key, 0) > 0) {
            closingAmount = null;
        } else {
            closingAmount = inventory.closingAmountByGroup.getOrDefault(key, BigDecimal.ZERO);
        }
        return new MetricCalculator.Totals(retail.retailQuantity(), retail.retailAmount(),
            retail.tagAmount(), retail.ticketCount(), closingQty, closingAmount);
    }

    private static MetricCalculator.Totals combineTotal(Accumulator accumulator, InventoryTotals inventory) {
        MetricCalculator.Totals retail = accumulator.totals();
        return new MetricCalculator.Totals(retail.retailQuantity(), retail.retailAmount(),
            retail.tagAmount(), retail.ticketCount(), inventory.totalClosingQty,
            inventory.totalClosingAmount);
    }

    /**
     * 校验合计 = 明细之和、分组行数之和 = 纳入行数；只校验可加指标，比例类不参与求和。
     * 库存指标：期末数量可加；库存金额在无成本缺失时可加，存在缺失时合计与对应组均为空。
     */
    private static void validate(List<MetricCalculator.Totals> groupTotals,
                                 MetricCalculator.Totals total, int includedRows, int totalRows,
                                 boolean inventoryRequested) {
        if (includedRows != totalRows) {
            throw new AggregationValidationException(
                "group rows " + includedRows + " != included rows " + totalRows);
        }
        requireEqual("retail_quantity", sum(groupTotals, MetricCalculator.Totals::retailQuantity),
            total.retailQuantity());
        requireEqual("retail_amount", sum(groupTotals, MetricCalculator.Totals::retailAmount),
            total.retailAmount());
        requireEqual("tag_amount", sum(groupTotals, MetricCalculator.Totals::tagAmount),
            total.tagAmount());
        if (inventoryRequested) {
            requireEqual("closing_inventory_qty",
                sum(groupTotals, MetricCalculator.Totals::closingQuantity), total.closingQuantity());
            if (total.closingAmount() != null) {
                for (MetricCalculator.Totals group : groupTotals) {
                    if (group.closingAmount() == null) {
                        throw new AggregationValidationException(
                            "inventory_amount: group amount missing while total is complete");
                    }
                }
                requireEqual("inventory_amount",
                    sum(groupTotals, MetricCalculator.Totals::closingAmount), total.closingAmount());
            }
        }
    }

    private static BigDecimal sum(List<MetricCalculator.Totals> totals,
                                  java.util.function.Function<MetricCalculator.Totals, BigDecimal> getter) {
        return totals.stream().map(getter).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void requireEqual(String metric, BigDecimal groupSum, BigDecimal total) {
        if (groupSum.compareTo(total) != 0) {
            throw new AggregationValidationException("metric " + metric + ": groups " + groupSum
                + " != total " + total);
        }
    }

    private record GroupKey(String store, String category) {
    }

    private record InventoryScopeOutcome(
        List<InventorySnapshotRow> snapshot,
        List<InventoryFlowRow> flows,
        Map<ProductKey, String> categories,
        int invalidRows,
        int scopeFilteredRows
    ) {
    }

    private record InventoryTotals(
        Map<GroupKey, BigDecimal> closingQtyByGroup,
        Map<GroupKey, BigDecimal> closingAmountByGroup,
        Map<GroupKey, Integer> missingCostByGroup,
        BigDecimal totalClosingQty,
        BigDecimal totalClosingAmount,
        int missingCosts,
        boolean truncated,
        boolean partial,
        String reason
    ) {
        static InventoryTotals empty() {
            return new InventoryTotals(Map.of(), Map.of(), Map.of(), BigDecimal.ZERO,
                BigDecimal.ZERO, 0, false, false, "");
        }
    }

    /**
     * 单组累加器：退货行按口径取负，吊牌金额按登记公式求和（退货符号待客户确认）。
     */
    private static final class Accumulator {

        private BigDecimal retailQuantity = BigDecimal.ZERO;
        private BigDecimal retailAmount = BigDecimal.ZERO;
        private BigDecimal tagAmount = BigDecimal.ZERO;
        private final Set<String> tickets = new HashSet<>();
        private int rows;

        void add(RowNormalizer.NormalizedRow row) {
            BigDecimal sign = row.type() == 2 ? BigDecimal.valueOf(-1) : BigDecimal.ONE;
            retailQuantity = retailQuantity.add(row.quantity().multiply(sign));
            retailAmount = retailAmount.add(row.actualAmount().multiply(sign));
            tagAmount = tagAmount.add(row.listAmount());
            if (row.ticketId() != null) {
                tickets.add(row.ticketId());
            }
            rows++;
        }

        int rows() {
            return rows;
        }

        MetricCalculator.Totals totals() {
            return new MetricCalculator.Totals(retailQuantity, retailAmount, tagAmount,
                tickets.size(), BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    public static class AggregationValidationException extends RuntimeException {
        public AggregationValidationException(String message) {
            super("汇总校验失败：" + message);
        }
    }
}
