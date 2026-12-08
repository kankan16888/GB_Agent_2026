package com.cdagent.tenant;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 所有业务查询必须经由此包装器执行：在事务内设置事务局部的 app.tenant_id。
 */
@Component
public class TenantTransaction {

    private final TransactionTemplate template;
    private final JdbcClient jdbc;

    public TenantTransaction(PlatformTransactionManager transactionManager, JdbcClient jdbc) {
        this.template = new TransactionTemplate(transactionManager);
        this.jdbc = jdbc;
    }

    public <T> T execute(Supplier<T> action) {
        return execute(TenantContext.requireTenantId(), action);
    }

    public <T> T execute(UUID tenantId, Supplier<T> action) {
        Objects.requireNonNull(tenantId, "tenantId");
        return template.execute(status -> {
            jdbc.sql("select set_config('app.tenant_id', :tenant, true)")
                .param("tenant", tenantId.toString())
                .query(String.class)
                .single();
            return action.get();
        });
    }
}
