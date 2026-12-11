package com.cdagent.dictionary;

import com.cdagent.scope.ScopeContext;
import com.cdagent.scope.ScopeGuard;
import com.cdagent.scope.ScopeService;
import com.cdagent.tenant.TenantContext;
import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * 把用户输入的门店/品类/商品关键词解析成编码集合，并立即做范围裁决。
 * 空结果表示“没有匹配”，不是“全量”。
 */
@Component
public class DimensionResolver {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;
    private final ScopeService scopeService;
    private final ScopeGuard scopeGuard;

    public DimensionResolver(JdbcClient jdbc, TenantTransaction tenantTransaction,
                             ScopeService scopeService, ScopeGuard scopeGuard) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
        this.scopeService = scopeService;
        this.scopeGuard = scopeGuard;
    }

    public List<String> resolveStore(UUID tenantId, String keyword) {
        return resolveStore(tenantId, TenantContext.requireUserId(), keyword);
    }

    public List<String> resolveStore(UUID tenantId, UUID userId, String keyword) {
        String term = normalize(keyword);
        if (term.isEmpty()) {
            return List.of();
        }
        ScopeContext scope = scopeService.resolve(tenantId, userId);
        List<String> stores = tenantTransaction.execute(tenantId, () -> jdbc.sql("""
                select code from store
                where tenant_id = :tenant
                  and (upper(code) = :exact or lower(name) like :like)
                order by code
                """)
            .param("tenant", tenantId)
            .param("exact", term.toUpperCase(Locale.ROOT))
            .param("like", "%" + term.toLowerCase(Locale.ROOT) + "%")
            .query(String.class)
            .list());
        if (!stores.isEmpty()) {
            scopeGuard.requireWithin(scope, stores, List.of());
        }
        return stores;
    }

    public List<String> resolveCategory(UUID tenantId, String keyword) {
        return resolveCategory(tenantId, TenantContext.requireUserId(), keyword);
    }

    public List<String> resolveCategory(UUID tenantId, UUID userId, String keyword) {
        String term = normalize(keyword);
        if (term.isEmpty()) {
            return List.of();
        }
        ScopeContext scope = scopeService.resolve(tenantId, userId);
        List<String> categories = tenantTransaction.execute(tenantId, () -> jdbc.sql("""
                with recursive tree as (
                  select c.id, c.code from category c
                  where c.tenant_id = :tenant
                    and (upper(c.code) = :exact or lower(c.name) like :like)
                  union
                  select c.id, c.code from category c join tree t on c.parent_id = t.id
                  where c.tenant_id = :tenant
                )
                select distinct code from tree order by code
                """)
            .param("tenant", tenantId)
            .param("exact", term.toUpperCase(Locale.ROOT))
            .param("like", "%" + term.toLowerCase(Locale.ROOT) + "%")
            .query(String.class)
            .list());
        if (!categories.isEmpty()) {
            scopeGuard.requireWithin(scope, List.of(), categories);
        }
        return categories;
    }

    /**
     * S2 没有商品主数据表，真实商品解析 BLOCKED；返回空集合表示暂不可解析，
     * 调用方必须显式提示，不能把空集合当成“全部商品”。
     */
    public List<String> resolveProduct(UUID tenantId, String keyword) {
        return List.of();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim();
    }
}
