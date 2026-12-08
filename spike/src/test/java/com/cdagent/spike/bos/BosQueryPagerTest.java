// spike/src/test/java/com/cdagent/spike/bos/BosQueryPagerTest.java
package com.cdagent.spike.bos;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BosQueryPagerTest {

    @Test
    void fetchesAllPagesUntilTotal() {
        var client = new FakeBosClient(250, 100);
        var pager = new BosQueryPager(client, 100, 200_000);

        var result = pager.fetchAll("C_ORDER", List.of("ID"), Map.of());

        assertEquals(250, result.rows().size());
        assertEquals(250, result.total());
        assertFalse(result.truncated());
        assertEquals(List.of(0, 100, 200), client.starts);
    }

    @Test
    void marksTruncatedWhenMaxRowsReached() {
        var client = new FakeBosClient(500, 100);
        var pager = new BosQueryPager(client, 100, 150);

        var result = pager.fetchAll("C_ORDER", List.of("ID"), Map.of());

        assertEquals(150, result.rows().size());
        assertTrue(result.truncated());
    }

    private static final class FakeBosClient implements BosClient {
        private final int total;
        private final int pageSize;
        final List<Integer> starts = new ArrayList<>();

        FakeBosClient(int total, int pageSize) {
            this.total = total;
            this.pageSize = pageSize;
        }

        @Override
        public BosPage query(String table, List<String> columns, Map<String, Object> params,
                             int start, int range) {
            starts.add(start);
            int remaining = Math.max(0, total - start);
            int size = Math.min(range, Math.min(pageSize, remaining));
            var rows = new ArrayList<Map<String, Object>>();
            for (int i = 0; i < size; i++) {
                rows.add(Map.of("ID", start + i));
            }
            return new BosPage(rows, total);
        }
    }
}
