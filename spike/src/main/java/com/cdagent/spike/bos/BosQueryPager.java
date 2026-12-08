// spike/src/main/java/com/cdagent/spike/bos/BosQueryPager.java
package com.cdagent.spike.bos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class BosQueryPager {

    public record PagedRows(List<Map<String, Object>> rows, int total, boolean truncated) {}

    private final BosClient client;
    private final int pageSize;
    private final int maxRows;

    public BosQueryPager(BosClient client, int pageSize, int maxRows) {
        this.client = client;
        this.pageSize = pageSize;
        this.maxRows = maxRows;
    }

    public PagedRows fetchAll(String table, List<String> columns, Map<String, Object> params) {
        var all = new ArrayList<Map<String, Object>>();
        int start = 0;
        int total = -1;

        while (true) {
            var page = client.query(table, columns, params, start, pageSize);
            if (total < 0) {
                total = page.total();
            }
            all.addAll(page.rows());

            if (page.rows().isEmpty() || all.size() >= total) {
                break;
            }
            if (all.size() >= maxRows) {
                break;
            }
            start += page.rows().size();
        }

        boolean truncated = all.size() > maxRows || (total > maxRows && all.size() >= maxRows);
        var limited = truncated ? new ArrayList<>(all.subList(0, maxRows)) : all;
        return new PagedRows(List.copyOf(limited), total, truncated);
    }
}
