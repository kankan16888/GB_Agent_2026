package com.cdagent.scope;

import com.cdagent.tenant.TenantTransaction;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * 门店：直接挂门店 + 区域展开；品类：直接挂品类 + 递归包含全部后代。
 * 任一维度为空即空集合（无数据，不是全量）。
 */
@Component
public class ScopeResolver {

    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;

    public ScopeResolver(JdbcClient jdbc, TenantTransaction tenantTransaction) {
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
    }

    public ResolvedScope resolve(UUID tenantId, UUID userId) {
        return tenantTransaction.execute(tenantId, () -> {
            List<String> stores = jdbc.sql("""
                    select code from (
                      select s.code from user_store_scope uss
                      join store s on s.id = uss.store_id and s.tenant_id = uss.tenant_id
                      where uss.tenant_id = :tenant and uss.user_id = :user
                      union
                      select s.code from user_region_scope urs
                      join store s on s.tenant_id = urs.tenant_id and s.region_code = urs.region_code
                      where urs.tenant_id = :tenant and urs.user_id = :user
                    ) scoped
                    order by code
                    """)
                .param("tenant", tenantId)
                .param("user", userId)
                .query(String.class)
                .list();

            List<String> categories = jdbc.sql("""
                    with recursive tree as (
                      select c.id, c.code from category c
                      where c.tenant_id = :tenant
                        and c.id in (select category_id from user_category_scope where user_id = :user)
                      union
                      select c.id, c.code from category c join tree t on c.parent_id = t.id
                      where c.tenant_id = :tenant
                    )
                    select distinct code from tree order by code
                    """)
                .param("tenant", tenantId)
                .param("user", userId)
                .query(String.class)
                .list();

            return new ResolvedScope(stores, categories);
        });
    }

    public record ResolvedScope(List<String> stores, List<String> categories) {
    }
}
