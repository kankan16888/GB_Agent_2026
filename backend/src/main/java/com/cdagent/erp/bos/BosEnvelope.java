package com.cdagent.erp.bos;

import java.util.List;
import java.util.Map;

/**
 * Bos 请求信封：form-urlencoded 的 transactions 字段始终是 transaction 数组。
 * v08 为默认协议；v2 为兼容别名，二者载荷一致。
 */
public final class BosEnvelope {

    private BosEnvelope() {
    }

    public static List<Map<String, Object>> v08(String command, Map<String, Object> params) {
        return List.of(transaction(command, params));
    }

    public static List<Map<String, Object>> v2(String command, Map<String, Object> params) {
        return List.of(transaction(command, params));
    }

    private static Map<String, Object> transaction(String command, Map<String, Object> params) {
        return Map.of("id", "1", "command", command, "params", params);
    }
}
