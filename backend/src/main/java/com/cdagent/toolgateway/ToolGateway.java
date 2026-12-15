package com.cdagent.toolgateway;

import com.cdagent.audit.AuditWriter;
import com.cdagent.erp.bos.BosConnector;
import com.cdagent.guard.PartialResult;
import com.cdagent.guard.QueryLimits;
import com.cdagent.mcp.ToolRegistry;
import com.cdagent.scope.ScopeViolationException;
import com.cdagent.tenant.TenantContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 工具网关：固定九步——身份 → 角色 → 白名单 → 参数/字段校验 → 范围注入 → 限额 → 执行 → 脱敏/截断 → 审计。
 * 只有本类可以调用 ToolRegistry.execute；控制器不直接接触工具实现。
 */
@Component
public class ToolGateway {

    private static final java.util.Set<String> MASKED_TOOLS = java.util.Set.of("erp.query", "erp.getObject");

    private final ToolRegistry toolRegistry;
    private final ToolPolicy toolPolicy;
    private final ParameterValidator parameterValidator;
    private final ScopeInjector scopeInjector;
    private final FieldMasker fieldMasker;
    private final AuditWriter auditWriter;
    private final ObjectProvider<QueryLimits> queryLimits;

    public ToolGateway(ToolRegistry toolRegistry, ToolPolicy toolPolicy, ParameterValidator parameterValidator,
                       ScopeInjector scopeInjector, FieldMasker fieldMasker, AuditWriter auditWriter,
                       ObjectProvider<QueryLimits> queryLimits) {
        this.toolRegistry = toolRegistry;
        this.toolPolicy = toolPolicy;
        this.parameterValidator = parameterValidator;
        this.scopeInjector = scopeInjector;
        this.fieldMasker = fieldMasker;
        this.auditWriter = auditWriter;
        this.queryLimits = queryLimits;
    }

    public ToolResult invoke(ToolContext context, String toolName, Map<String, Object> args) {
        long begin = System.nanoTime();
        String toolCallId = UUID.randomUUID().toString();
        Map<String, Object> safeArgs = args == null ? Map.of() : args;
        QueryLimits limits = queryLimits.getIfAvailable();
        boolean acquired = false;

        try {
            toolPolicy.requireRole(context.roles());
            parameterValidator.validate(context, toolName, safeArgs);

            ScopeInjector.Decision decision = scopeInjector.inject(context, toolName, safeArgs);
            if (decision.noData()) {
                Map<String, Object> data = emptyData(toolName, safeArgs);
                audit(context, toolName, toolCallId, safeArgs, 0, "empty", begin, null);
                return new ToolResult(toolName, "empty_scope", data, 0, false, toolCallId,
                    elapsedMs(begin), List.of());
            }

            if (limits != null) {
                limits.acquire(context.tenantId(), context.userId());
                acquired = true;
            }

            Object data = limits == null
                ? toolRegistry.execute(toolName, decision.args(), context)
                : limits.runWithTimeout(() -> executeInTimeoutThread(context, toolName, decision.args()));
            boolean costAllowed = MASKED_TOOLS.contains(toolName)
                && toolPolicy.canViewCost(context.tenantId(), context.userId());
            FieldMasker.Masked masked = fieldMasker.mask(context, toolName, decision.args(), data, costAllowed);

            int rows = rowCount(masked.data());
            boolean truncated = truncated(masked.data());
            String status = "ok";
            Object resultData = masked.data();
            if (limits != null) {
                PartialResult guard = limits.evaluate(rows, QueryLimits.estimateBytes(masked.data()),
                    explicitTruncated(masked.data()), partial(masked.data()), partialReason(masked.data()));
                resultData = markGuard(masked.data(), guard);
                truncated = truncated || guard.truncated();
                status = guard.partial() ? "partial" : (guard.truncated() ? "truncated" : "ok");
            }
            audit(context, toolName, toolCallId, safeArgs, rows, status, begin, null);
            return new ToolResult(toolName, status, resultData, rows, truncated,
                toolCallId, elapsedMs(begin), masked.fields());
        } catch (RuntimeException e) {
            if (e instanceof ScopeViolationException || e instanceof ScopeInjector.ScopeNotEnforceableException) {
                auditScopeViolation(context, safeArgs, toolCallId);
            } else if (e instanceof AccessDeniedException) {
                auditForbidden(context, toolCallId);
            }
            audit(context, toolName, toolCallId, safeArgs, 0, "error", begin, errorCode(e));
            throw e;
        } finally {
            if (acquired) {
                limits.release(context.tenantId(), context.userId());
            }
        }
    }

    /**
     * 限额会把工具执行切到独立线程；租户上下文是 ThreadLocal，必须在新线程内重新绑定，
     * 否则仓储层读取连接配置会因缺少租户而失败。
     */
    private Object executeInTimeoutThread(ToolContext context, String toolName, Map<String, Object> args) {
        var previousTenant = TenantContext.currentTenantId();
        var previousUser = TenantContext.currentUserId();
        TenantContext.set(context.tenantId(), context.userId());
        try {
            return toolRegistry.execute(toolName, args, context);
        } finally {
            if (previousTenant.isPresent() && previousUser.isPresent()) {
                TenantContext.set(previousTenant.get(), previousUser.get());
            } else {
                TenantContext.clear();
            }
        }
    }

    private void audit(ToolContext context, String toolName, String toolCallId, Map<String, Object> args,
                       int rows, String status, long begin, String error) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("tool_call_id", toolCallId);
        detail.put("args_summary", summary(args));
        detail.put("scope", Map.of(
            "stores", context.scope() == null ? 0 : context.scope().stores().size(),
            "categories", context.scope() == null ? 0 : context.scope().categories().size()));
        detail.put("rows", rows);
        detail.put("duration_ms", elapsedMs(begin));
        detail.put("status", status);
        detail.put("trace_id", context.traceId());
        if (error != null) {
            detail.put("error", error);
        }
        auditWriter.append(context.tenantId(), context.userId(), "tool.call", "tool", toolName,
            error == null ? "success" : "error", null, null, context.traceId(), detail);
    }

    private void auditScopeViolation(ToolContext context, Map<String, Object> args, String toolCallId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("tool_call_id", toolCallId);
        detail.put("args_summary", summary(args));
        detail.put("scope", Map.of(
            "stores", context.scope() == null ? 0 : context.scope().stores().size(),
            "categories", context.scope() == null ? 0 : context.scope().categories().size()));
        auditWriter.append(context.tenantId(), context.userId(), "security.scope_violation", "scope", null,
            "denied", null, null, context.traceId(), detail);
    }

    private void auditForbidden(ToolContext context, String toolCallId) {
        auditWriter.append(context.tenantId(), context.userId(), "security.forbidden", "tool", null,
            "denied", null, null, context.traceId(), Map.of("tool_call_id", toolCallId));
    }

    /**
     * 审计只记录结构信息（表、列数、过滤字段名、分页），不记录过滤值、关键词或主键值。
     */
    private static Map<String, Object> summary(Map<String, Object> args) {
        Map<String, Object> summary = new LinkedHashMap<>();
        if (args.get("table") instanceof String table) {
            summary.put("table", table);
        }
        if (args.get("columns") instanceof List<?> columns) {
            summary.put("column_count", columns.size());
        }
        if (args.get("filters") instanceof Map<?, ?> filters) {
            summary.put("filter_fields", filters.keySet().stream().map(String::valueOf).sorted().toList());
        }
        if (args.get("page_size") != null) {
            summary.put("page_size", args.get("page_size"));
        }
        if (args.get("offset") != null) {
            summary.put("offset", args.get("offset"));
        }
        if (args.get("keyword") instanceof String keyword) {
            summary.put("keyword_length", keyword.length());
        }
        if (args.containsKey("id")) {
            summary.put("has_id", true);
        }
        return summary;
    }

    private static Map<String, Object> emptyData(String toolName, Map<String, Object> args) {
        String table = args.get("table") instanceof String value ? value.toUpperCase(java.util.Locale.ROOT) : "";
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("table", table);
        data.put("scope_status", "empty");
        switch (toolName) {
            case "erp.query" -> {
                data.put("rows", List.of());
                data.put("total_rows", 0);
                data.put("page_size", args.getOrDefault("page_size", 100));
                data.put("offset", args.getOrDefault("offset", 0));
                data.put("has_more", false);
            }
            case "erp.count" -> data.put("count", 0);
            case "erp.getObject" -> {
                data.put("found", false);
                data.put("row", null);
            }
            default -> {
            }
        }
        return data;
    }

    private static int rowCount(Object data) {
        if (data instanceof Map<?, ?> body) {
            if (body.get("rows") instanceof List<?> rows) {
                return rows.size();
            }
            if (body.get("row") instanceof Map<?, ?>) {
                return 1;
            }
            if (body.get("matches") instanceof List<?> matches) {
                return matches.size();
            }
            if (body.get("tables") instanceof List<?> tables) {
                return tables.size();
            }
            if (body.get("fields") instanceof List<?> fields) {
                return fields.size();
            }
        }
        return 0;
    }

    private static boolean truncated(Object data) {
        if (data instanceof Map<?, ?> body) {
            return Boolean.TRUE.equals(body.get("truncated")) || Boolean.TRUE.equals(body.get("has_more"));
        }
        return false;
    }

    private static boolean partial(Object data) {
        return data instanceof Map<?, ?> body && Boolean.TRUE.equals(body.get("partial"));
    }

    /**
     * has_more 只表示还有下一页，不等于被截断；护栏只把显式 truncated 当作来源截断。
     */
    private static boolean explicitTruncated(Object data) {
        return data instanceof Map<?, ?> body && Boolean.TRUE.equals(body.get("truncated"));
    }

    private static String partialReason(Object data) {
        if (data instanceof Map<?, ?> body && body.get("partial_reason") instanceof String reason) {
            return reason;
        }
        return "";
    }

    /**
     * 只在截断或部分失败时补充护栏标记，保持正常工具响应结构不变。
     */
    private static Object markGuard(Object data, PartialResult guard) {
        if (guard.completeResult() || !(data instanceof Map<?, ?> body)) {
            return data;
        }
        Map<String, Object> marked = new LinkedHashMap<>();
        body.forEach((key, value) -> marked.put(String.valueOf(key), value));
        marked.put("truncated", guard.truncated());
        marked.put("partial", guard.partial());
        marked.put("partial_bytes", guard.bytes());
        if (!guard.reason().isEmpty()) {
            marked.put("guard_reason", guard.reason());
        }
        return marked;
    }

    private static long elapsedMs(long begin) {
        return (System.nanoTime() - begin) / 1_000_000;
    }

    private static String errorCode(RuntimeException error) {
        if (error instanceof ToolRegistry.UnknownToolException) {
            return "unknown_tool";
        }
        if (error instanceof ToolRegistry.InvalidToolArgumentsException
            || error instanceof com.cdagent.dictionary.UnknownFieldException
            || error instanceof com.cdagent.dictionary.UnknownTableException) {
            return "invalid_arguments";
        }
        if (error instanceof ScopeViolationException) {
            return "scope_violation";
        }
        if (error instanceof ScopeInjector.ScopeNotEnforceableException) {
            return "scope_not_enforceable";
        }
        if (error instanceof AccessDeniedException) {
            return "forbidden";
        }
        if (error instanceof QueryLimits.LimitExceededException) {
            return "rate_limited";
        }
        if (error instanceof QueryLimits.ToolTimeoutException) {
            return "tool_timeout";
        }
        if (error instanceof BosConnector.BosAuthException) {
            return "erp_auth_failed";
        }
        if (error instanceof BosConnector.BosTimeoutException) {
            return "erp_timeout";
        }
        if (error instanceof BosConnector.BosRateLimitedException) {
            return "erp_rate_limited";
        }
        if (error instanceof BosConnector.BosProtocolException) {
            return "erp_protocol_error";
        }
        return "error";
    }

    public record ToolResult(
        String tool,
        String status,
        Object data,
        int rows,
        boolean truncated,
        String toolCallId,
        long durationMs,
        List<String> maskedFields
    ) {
    }
}
