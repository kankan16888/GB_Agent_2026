package com.cdagent.toolgateway;

import com.cdagent.audit.AuditWriter;
import com.cdagent.guard.PartialResult;
import com.cdagent.guard.QueryLimits;
import com.cdagent.mcp.ToolRegistry;
import com.cdagent.scope.ScopeContext;
import com.cdagent.tenant.TenantContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 回归：限额把工具执行切到独立线程后，租户上下文必须在新线程内可用。
 * 缺少该绑定时，真实网关会在读取 ERP 连接配置处报 502。
 */
class ToolGatewayTimeoutContextTest {

    private static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Test
    void bindsTenantContextInsideTimeoutThread() {
        ToolRegistry registry = mock(ToolRegistry.class);
        when(registry.execute(eq("erp.ping"), anyMap(), any())).thenAnswer(invocation -> {
            assertEquals(TENANT, TenantContext.requireTenantId());
            assertEquals(USER, TenantContext.requireUserId());
            return Map.of("ok", true);
        });

        ToolPolicy toolPolicy = mock(ToolPolicy.class);
        ParameterValidator validator = mock(ParameterValidator.class);
        ScopeInjector injector = mock(ScopeInjector.class);
        Map<String, Object> args = Map.of();
        when(injector.inject(any(), anyString(), anyMap()))
            .thenReturn(new ScopeInjector.Decision(args, false));

        FieldMasker masker = mock(FieldMasker.class);
        when(masker.mask(any(), anyString(), anyMap(), any(), anyBoolean()))
            .thenReturn(new FieldMasker.Masked(Map.of("ok", true), List.of()));

        AuditWriter auditWriter = mock(AuditWriter.class);
        QueryLimits limits = mock(QueryLimits.class);
        when(limits.runWithTimeout(any())).thenAnswer(invocation -> runInOtherThread(invocation.getArgument(0)));
        when(limits.evaluate(anyInt(), anyLong(), anyBoolean(), anyBoolean(), any()))
            .thenReturn(PartialResult.complete(1, 1));

        @SuppressWarnings("unchecked")
        ObjectProvider<QueryLimits> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(limits);

        ToolGateway gateway = new ToolGateway(registry, toolPolicy, validator, injector, masker, auditWriter, provider);
        ToolContext context = context();

        TenantContext.set(TENANT, USER);
        try {
            assertDoesNotThrow(() -> gateway.invoke(context, "erp.ping", args));
            assertEquals(TENANT, TenantContext.requireTenantId());
        } finally {
            TenantContext.clear();
        }
        verify(registry).execute(eq("erp.ping"), same(args), same(context));
    }

    private static Object runInOtherThread(Supplier<?> supplier) throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            return executor.submit(supplier::get).get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    private static ToolContext context() {
        Instant now = Instant.now();
        ScopeContext scope = new ScopeContext(TENANT, USER, List.of("318"), List.of("3098"), Map.of(),
            now, now.plusSeconds(3600), "test");
        return new ToolContext(TENANT, USER, Set.of("merchandise_specialist"), scope, "trace");
    }
}
