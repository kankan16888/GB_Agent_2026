package com.cdagent.guard;

/**
 * 护栏判定结果：truncated 表示达到行数/字节上限，partial 表示来源部分失败。
 * 两者都必须带原因，且不得被上层当作成功全量。
 */
public record PartialResult(
    boolean truncated,
    boolean partial,
    int rowsReturned,
    long bytes,
    String reason
) {

    public PartialResult {
        reason = reason == null ? "" : reason.trim();
        if (truncated && reason.isEmpty()) {
            throw new IllegalArgumentException("truncated reason required");
        }
        if (partial && reason.isEmpty()) {
            throw new IllegalArgumentException("partial reason required");
        }
        if (rowsReturned < 0 || bytes < 0) {
            throw new IllegalArgumentException("rowsReturned and bytes must not be negative");
        }
    }

    public static PartialResult complete(int rowsReturned, long bytes) {
        return new PartialResult(false, false, rowsReturned, bytes, "");
    }

    public static PartialResult truncated(int rowsReturned, long bytes, String reason) {
        return new PartialResult(true, false, rowsReturned, bytes, reason);
    }

    public static PartialResult partial(int rowsReturned, long bytes, String reason) {
        return new PartialResult(false, true, rowsReturned, bytes, reason);
    }

    public boolean completeResult() {
        return !truncated && !partial;
    }
}
