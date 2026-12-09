package com.cdagent.erp.bos;

import java.util.Set;

/**
 * Bos 错误归一：HTTP 状态、sip_status 与 transaction code 统一映射为连接器异常。
 * 异常消息只包含错误码与截断后的服务端提示，绝不包含 appSecret 或完整签名。
 */
public final class BosErrorMapper {

    // 错误码集合来自接口文档整理，真实环境错误码需在 G1 解锁后抽样校验。
    private static final Set<String> AUTH_STATUSES = Set.of(
        "1001", "1003", "1004", "1005", "1006", "1007", "1008", "1009", "1012", "1013");

    private BosErrorMapper() {
    }

    public static RuntimeException sipStatus(String status) {
        String normalized = status == null ? "" : status.trim();
        if (AUTH_STATUSES.contains(normalized)) {
            return new BosConnector.BosAuthException("Bos 认证失败（sip_status=" + normalized + "）");
        }
        return new BosConnector.BosProtocolException(
            "Bos 请求失败（sip_status=" + (normalized.isEmpty() ? "missing" : normalized) + "）");
    }

    public static RuntimeException transactionError(int code, String message) {
        String detail = message == null || message.isBlank() ? "" : "：" + sanitize(message);
        return new BosConnector.BosProtocolException("Bos 命令失败（code=" + code + "）" + detail);
    }

    private static String sanitize(String message) {
        String cleaned = message.replaceAll("[\\r\\n\\t]", " ").trim();
        return cleaned.length() > 200 ? cleaned.substring(0, 200) + "..." : cleaned;
    }
}
