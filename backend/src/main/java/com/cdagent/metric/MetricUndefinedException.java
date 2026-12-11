package com.cdagent.metric;

/**
 * 未登记指标一律提示“口径未定义”，模型不得自创指标。
 */
public class MetricUndefinedException extends RuntimeException {

    public MetricUndefinedException(String name) {
        super("口径未定义：" + name);
    }

    public MetricUndefinedException(String name, String version) {
        super("口径未定义：" + name + "（版本 " + version + "）");
    }
}
