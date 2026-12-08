package com.cdagent.scope;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 工具网关范围裁决：请求范围必须完全落在授权范围内，越权即拒绝（403）。
 */
@Component
public class ScopeGuard {

    public void requireWithin(ScopeContext allowed, List<String> stores, List<String> categories) {
        List<String> requestedStores = stores == null ? List.of() : stores;
        List<String> requestedCategories = categories == null ? List.of() : categories;
        if (!allowed.stores().containsAll(requestedStores)
            || !allowed.categories().containsAll(requestedCategories)) {
            throw new ScopeViolationException();
        }
    }
}
