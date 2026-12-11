package com.cdagent.metric;

import java.util.List;

/**
 * 同一指标存在多个版本或多种定义时，必须让用户显式选择，不能默认取一个。
 */
public class MetricAmbiguousException extends RuntimeException {

    private final List<String> candidates;

    public MetricAmbiguousException(String name, List<String> candidates) {
        super("指标存在多个定义，请显式选择：" + name + " -> " + String.join(", ", candidates));
        this.candidates = List.copyOf(candidates);
    }

    public List<String> getCandidates() {
        return candidates;
    }
}
