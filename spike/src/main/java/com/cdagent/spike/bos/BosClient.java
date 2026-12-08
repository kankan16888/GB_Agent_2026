// spike/src/main/java/com/cdagent/spike/bos/BosClient.java
package com.cdagent.spike.bos;

import java.util.List;
import java.util.Map;

public interface BosClient {
    BosPage query(String table, List<String> columns, Map<String, Object> params, int start, int range);
}
