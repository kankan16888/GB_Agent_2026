package com.cdagent.toolgateway;

import com.cdagent.dictionary.UnknownFieldException;
import com.cdagent.dictionary.UnknownTableException;
import com.cdagent.erp.bos.BosConnector;
import com.cdagent.guard.QueryLimits;
import com.cdagent.mcp.ToolRegistry;
import com.cdagent.scope.ScopeService;
import com.cdagent.scope.ScopeViolationException;
import com.cdagent.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * 工具调用唯一入口：租户与范围只从服务端会话构造，请求体只作为工具参数。
 * 未知工具 404、非法参数 400、越权 403、超限 429、ERP 不可用 502/504。
 */
@RestController
public class ToolController {

    private final ToolGateway toolGateway;
    private final ToolPolicy toolPolicy;
    private final ScopeService scopeService;

    public ToolController(ToolGateway toolGateway, ToolPolicy toolPolicy, ScopeService scopeService) {
        this.toolGateway = toolGateway;
        this.toolPolicy = toolPolicy;
        this.scopeService = scopeService;
    }

    @PostMapping("/api/tools/{tool}")
    public ResponseEntity<?> invoke(@PathVariable String tool,
                                    @RequestBody(required = false) Map<String, Object> args,
                                    HttpServletRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        UUID userId = TenantContext.requireUserId();
        ToolContext context = new ToolContext(tenantId, userId, toolPolicy.roles(tenantId, userId),
            scopeService.resolveCurrent(), traceId(request));

        try {
            return ResponseEntity.ok(toolGateway.invoke(context, tool, args));
        } catch (ToolRegistry.UnknownToolException e) {
            return error(HttpStatus.NOT_FOUND, "unknown_tool");
        } catch (ToolRegistry.InvalidToolArgumentsException | UnknownFieldException
                 | UnknownTableException e) {
            return error(HttpStatus.BAD_REQUEST, "invalid_arguments");
        } catch (ScopeViolationException e) {
            return error(HttpStatus.FORBIDDEN, "scope_violation");
        } catch (ScopeInjector.ScopeNotEnforceableException e) {
            return error(HttpStatus.FORBIDDEN, "scope_not_enforceable");
        } catch (AccessDeniedException e) {
            return error(HttpStatus.FORBIDDEN, "forbidden");
        } catch (QueryLimits.LimitExceededException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", "1")
                .body(Map.of("error", "rate_limited"));
        } catch (QueryLimits.ToolTimeoutException e) {
            return ResponseEntity.status(HttpStatus.GATEWAY_TIMEOUT)
                .body(Map.of("error", "tool_timeout", "async_eligible", true));
        } catch (BosConnector.BosRateLimitedException e) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", "60")
                .body(Map.of("error", "erp_rate_limited"));
        } catch (BosConnector.BosAuthException e) {
            return error(HttpStatus.BAD_GATEWAY, "erp_auth_failed");
        } catch (BosConnector.BosTimeoutException e) {
            return error(HttpStatus.GATEWAY_TIMEOUT, "erp_timeout");
        } catch (BosConnector.BosProtocolException | IllegalStateException e) {
            return error(HttpStatus.BAD_GATEWAY, "erp_unavailable");
        }
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code) {
        return ResponseEntity.status(status).body(Map.of("error", code));
    }

    private static String traceId(HttpServletRequest request) {
        String header = request.getHeader("X-Trace-Id");
        if (header != null && header.matches("[A-Za-z0-9_-]{1,64}")) {
            return header;
        }
        return UUID.randomUUID().toString();
    }
}
