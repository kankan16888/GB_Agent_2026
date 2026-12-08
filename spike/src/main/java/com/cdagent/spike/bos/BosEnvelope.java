// spike/src/main/java/com/cdagent/spike/bos/BosEnvelope.java
package com.cdagent.spike.bos;

import java.util.List;
import java.util.Map;

public final class BosEnvelope {

    private BosEnvelope() {}

    public static Map<String, Object> v08(String command, Map<String, Object> params) {
        return Map.of("transactions", List.of(command(command, params)));
    }

    public static List<Map<String, Object>> v2(String command, Map<String, Object> params) {
        return List.of(command(command, params));
    }

    private static Map<String, Object> command(String command, Map<String, Object> params) {
        return Map.of("id", "1", "command", command, "params", params);
    }
}
