package com.cdagent.aggregate;

import com.cdagent.inventory.InventoryBackCalculator;
import com.cdagent.inventory.InventoryFlowRow;
import com.cdagent.inventory.InventorySnapshotRow;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 库存数据来源抽象：当前快照（V_FA_V_STORAGE1）、库存流水（FA_STORAGE_FTP，按 CHANGEDATE）、
 * 款号（店铺+商品）到品类与成本单价的映射。
 * 生产实现必须经工具网关取数；测试与固定夹具可用 {@link InventoryBatch#fixed}，禁止绕过网关直连 Bos。
 */
public interface InventorySource {

    InventoryBatch load(AggregationRequest request);

    /**
     * 一批库存数据及来源状态。categories 键为店铺+商品；unitCosts 为已解析的成本单价
     * （《经销商商品成本》PERCOST，缺失时由来源按 Q4 以款号 PRECOST 兜底，仍缺失则不放入）。
     * truncated 表示达到行数上限被截断，partial 表示来源部分失败；partial=true 时 reason 必填。
     */
    record InventoryBatch(
        List<InventorySnapshotRow> snapshot,
        List<InventoryFlowRow> flows,
        Map<InventoryBackCalculator.ProductKey, String> categories,
        Map<InventoryBackCalculator.ProductKey, BigDecimal> unitCosts,
        boolean truncated,
        boolean partial,
        OffsetDateTime dataTime,
        String reason
    ) {
        public InventoryBatch {
            snapshot = snapshot == null ? List.of() : List.copyOf(snapshot);
            flows = flows == null ? List.of() : List.copyOf(flows);
            categories = categories == null ? Map.of() : Map.copyOf(categories);
            unitCosts = unitCosts == null ? Map.of() : Map.copyOf(unitCosts);
            dataTime = dataTime == null ? OffsetDateTime.now() : dataTime;
            reason = reason == null ? "" : reason.trim();
            if (partial && reason.isEmpty()) {
                throw new IllegalArgumentException("partial reason required");
            }
        }

        public static InventoryBatch fixed(List<InventorySnapshotRow> snapshot,
                                           List<InventoryFlowRow> flows,
                                           Map<InventoryBackCalculator.ProductKey, String> categories,
                                           Map<InventoryBackCalculator.ProductKey, BigDecimal> unitCosts) {
            return new InventoryBatch(snapshot, flows, categories, unitCosts, false, false,
                OffsetDateTime.now(), "");
        }
    }
}
