package com.cdagent.aggregate;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 汇总数据来源抽象。生产实现 {@link BosRowSource} 必须经工具网关取数；
 * 测试与固定夹具可用 {@link RowBatch#fixed(List)}，禁止绕过网关直连 Bos。
 */
public interface ErpRowSource {

    RowBatch load(AggregationRequest request);

    /**
     * 一批明细及来源状态。truncated 表示达到行数上限被截断，partial 表示来源部分失败；
     * 两者都必须在结果中显式呈现，不得当作全量；partial=true 时 reason 必填。
     */
    record RowBatch(
        List<Map<String, Object>> rows,
        boolean truncated,
        boolean partial,
        OffsetDateTime dataTime,
        String reason
    ) {
        public RowBatch {
            rows = rows == null ? List.of() : List.copyOf(rows);
            dataTime = dataTime == null ? OffsetDateTime.now() : dataTime;
            reason = reason == null ? "" : reason.trim();
            if (partial && reason.isEmpty()) {
                throw new IllegalArgumentException("partial reason required");
            }
        }

        public RowBatch(List<Map<String, Object>> rows, boolean truncated, boolean partial,
                        OffsetDateTime dataTime) {
            this(rows, truncated, partial, dataTime, "");
        }

        public static RowBatch fixed(List<Map<String, Object>> rows) {
            return new RowBatch(rows, false, false, OffsetDateTime.now(), "");
        }
    }
}
