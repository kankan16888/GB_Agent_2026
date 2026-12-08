package com.cdagent.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * 从服务端会话解析租户与用户，写入请求级 ThreadLocal。
 * 请求头 X-Tenant-Id 与 tenantId 参数一律忽略。
 */
@Component
public class TenantContextFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            UUID tenantId = (UUID) session.getAttribute(TenantContext.TENANT_ID);
            UUID userId = (UUID) session.getAttribute(TenantContext.USER_ID);
            if (tenantId != null && userId != null) {
                TenantContext.set(tenantId, userId);
            }
        }
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }
}
