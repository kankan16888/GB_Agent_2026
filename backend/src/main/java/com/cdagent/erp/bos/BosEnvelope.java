package com.cdagent.erp.bos;

import java.util.List;
import java.util.Map;

/**
 * 两种 Bos 请求信封：v08 以 transactions 包装，v2 直接使用顶层数组。
 */
public final class BosEnvelope {

    private BosEnvelope() {
    }

    public static Map<String, Object> v08(String command, Map<String, Object> params) {
        return Map.of("transactions", List.of(transaction(command, params)));
    }

    public static List<Map<String, Object>> v2(String command, Map<String, Object> params) {
        return List.of(transaction(command, params));
    }

    private static Map<String, Object> transaction(String command, Map<String, Object> params) {
        return Map.of("id", "1", "command", command, "params", params);
    }
}
