package com.cdagent.aggregate;

import com.cdagent.toolgateway.ToolGateway;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 生产数据来源：经 S2-T4 工具网关的 erp.query 分页拉取明细，禁止直接调用 Bos 连接器。
 * 网关已注入门店 × 品类范围并做字段校验；日期范围以 Bos 范围语法下推，
 * 引擎仍按本地日期二次过滤，保证下推失败时口径不扩大。
 */
public final class BosRowSource implements ErpRowSource {

    private static final int MAX_ROWS = 200_000;
    private static final int MAX_PAGE_SIZE = 500;
    private static final List<String> COLUMNS = List.of(
        "M_RETAIL_ID;C_STORE_ID", "M_PRODUCT_ID;M_DIM1_ID", "M_RETAIL_ID;BILLDATE",
        "M_RETAIL_ID;RETAILBILLTYPE", "QTY", "TOT_AMT_LIST", "TOT_AMT_ACTUAL",
        "ISACTIVE", "M_RETAIL_ID");
    private static final String DATE_COLUMN = "M_RETAIL_ID;BILLDATE";

    private final ToolGateway gateway;

    public BosRowSource(ToolGateway gateway) {
        this.gateway = gateway;
    }

    @Override
    public RowBatch load(AggregationRequest request) {
        List<Map<String, Object>> rows = new ArrayList<>();
        boolean truncated = false;
        boolean partial = false;
        String reason = "";
        int offset = 0;
        int pageSize = Math.min(request.pageSize(), MAX_PAGE_SIZE);

        while (true) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("table", request.table());
            args.put("columns", COLUMNS);
            Map<String, Object> filters = dateFilters(request);
            if (filters != null) {
                args.put("filters", filters);
            }
            args.put("page_size", pageSize);
            args.put("offset", offset);

            ToolGateway.ToolResult result = gateway.invoke(request.context(), "erp.query", args);
            if (!"ok".equals(result.status())) {
                if (!"empty_scope".equals(result.status())) {
                    partial = true;
                    reason = "tool_status:" + result.status();
                }
                break;
            }

            Map<?, ?> data = result.data() instanceof Map<?, ?> body ? body : Map.of();
            List<?> pageRows = data.get("rows") instanceof List<?> list ? list : List.of();
            for (Object item : pageRows) {
                if (item instanceof Map<?, ?> row) {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    row.forEach((key, value) -> copy.put(String.valueOf(key), value));
                    rows.add(copy);
                }
            }
            if (Boolean.TRUE.equals(data.get("partial"))) {
                partial = true;
                reason = data.get("partial_reason") instanceof String text && !text.isBlank()
                    ? text : "tool_partial";
            }

            boolean hasMore = Boolean.TRUE.equals(data.get("has_more"));
            offset += pageRows.size();
            if (!hasMore) {
                break;
            }
            if (pageRows.isEmpty()) {
                truncated = true;
                reason = "empty_page_with_more";
                break;
            }
            if (offset >= MAX_ROWS) {
                truncated = true;
                reason = "row_limit_exceeded";
                break;
            }
        }

        return new RowBatch(rows, truncated, partial, OffsetDateTime.now(), reason);
    }

    /**
     * 真实 Bos 的范围语法为 {@code yyyyMMdd~yyyyMMdd}；未给出边界时用极值覆盖。
     */
    private static Map<String, Object> dateFilters(AggregationRequest request) {
        if (request.from() == null && request.to() == null) {
            return null;
        }
        String from = request.from() == null ? "19000101" : request.from().format(DateTimeFormatter.BASIC_ISO_DATE);
        String to = request.to() == null ? "99991231" : request.to().format(DateTimeFormatter.BASIC_ISO_DATE);
        return Map.of(DATE_COLUMN, from + "~" + to);
    }
}
