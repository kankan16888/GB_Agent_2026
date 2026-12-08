package com.cdagent.tenant;

import com.cdagent.audit.AuditWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * 从服务端会话解析租户与用户，写入请求级 ThreadLocal。
 * 请求头 X-Tenant-Id 与 tenantId 参数一律忽略；已登录请求若携带这类声明，写审计留痕。
 */
@Component
public class TenantContextFilter extends OncePerRequestFilter {

    private final AuditWriter auditWriter;

    public TenantContextFilter(AuditWriter auditWriter) {
        this.auditWriter = auditWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws IOException, ServletException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            UUID tenantId = (UUID) session.getAttribute(TenantContext.TENANT_ID);
            UUID userId = (UUID) session.getAttribute(TenantContext.USER_ID);
            if (tenantId != null && userId != null) {
                TenantContext.set(tenantId, userId);
                auditForgedClaim(request, tenantId, userId);
            }
        }
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private void auditForgedClaim(HttpServletRequest request, UUID tenantId, UUID userId) {
        String header = request.getHeader("X-Tenant-Id");
        String parameter = request.getParameter("tenantId");
        boolean hasHeader = header != null && !header.isBlank();
        boolean hasParameter = parameter != null && !parameter.isBlank();
        if (!hasHeader && !hasParameter) {
            return;
        }
        auditWriter.append(tenantId, userId, "security.tenant_claim_ignored", "request", null, "ignored",
            request.getRemoteAddr(), request.getHeader("User-Agent"), UUID.randomUUID().toString(),
            Map.of("header", hasHeader ? header : "", "parameter", hasParameter ? parameter : ""));
    }
}
