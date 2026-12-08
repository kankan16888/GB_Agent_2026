package com.cdagent.auth;

import com.cdagent.audit.AuditWriter;
import com.cdagent.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 处理 @RequirePermission：拒绝返回 403 并写 security.forbidden 审计。
 */
@Component
public class PermissionInterceptor implements HandlerInterceptor {

    private final AuthzService authzService;
    private final AuditWriter auditWriter;

    public PermissionInterceptor(AuthzService authzService, AuditWriter auditWriter) {
        this.authzService = authzService;
        this.auditWriter = auditWriter;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws Exception {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequirePermission annotation = handlerMethod.getMethodAnnotation(RequirePermission.class);
        if (annotation == null) {
            annotation = handlerMethod.getBeanType().getAnnotation(RequirePermission.class);
        }
        if (annotation == null) {
            return true;
        }

        UUID tenantId = TenantContext.requireTenantId();
        UUID userId = TenantContext.requireUserId();
        try {
            authzService.requireAny(tenantId, userId, annotation.value());
            return true;
        } catch (AccessDeniedException e) {
            auditWriter.append(tenantId, userId, "security.forbidden", "permission",
                Arrays.stream(annotation.value()).map(Enum::name).collect(Collectors.joining(",")),
                "denied", request.getRemoteAddr(), request.getHeader("User-Agent"),
                UUID.randomUUID().toString(), Map.of("path", request.getRequestURI()));
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"forbidden\"}");
            return false;
        }
    }
}
