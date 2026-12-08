package com.cdagent.scope;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 数据范围上下文：门店集合 × 品类集合。空集合表示无数据，不是全量。
 * 构造时排序去重，保证签名与快照稳定。
 */
public record ScopeContext(
    UUID tenantId,
    UUID userId,
    List<String> stores,
    List<String> categories,
    Map<String, String> attributes,
    Instant issuedAt,
    Instant expiresAt,
    String kid
) {
    public ScopeContext {
        stores = List.copyOf(new TreeSet<>(stores));
        categories = List.copyOf(new TreeSet<>(categories));
        attributes = Collections.unmodifiableMap(new TreeMap<>(attributes));
    }
}
