package com.cdagent.security;

import com.cdagent.audit.AuditWriter;
import com.cdagent.tenant.TenantContext;
import com.cdagent.tenant.TenantTransaction;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
public class LoginController {

    private final TenantAuthenticationService authenticationService;
    private final AuditWriter auditWriter;
    private final SecurityContextRepository securityContextRepository;
    private final JdbcClient jdbc;
    private final TenantTransaction tenantTransaction;

    public LoginController(TenantAuthenticationService authenticationService, AuditWriter auditWriter,
                           SecurityContextRepository securityContextRepository, JdbcClient jdbc,
                           TenantTransaction tenantTransaction) {
        this.authenticationService = authenticationService;
        this.auditWriter = auditWriter;
        this.securityContextRepository = securityContextRepository;
        this.jdbc = jdbc;
        this.tenantTransaction = tenantTransaction;
    }

    @PostMapping("/api/auth/login")
    public ResponseEntity<LoginResponse> login(@RequestBody LoginRequest request,
                                               HttpServletRequest httpRequest,
                                               HttpServletResponse httpResponse) {
        String traceId = UUID.randomUUID().toString();
        var outcome = authenticationService.authenticate(
            request.tenantCode(), request.username(), request.password());

        if (!outcome.succeeded()) {
            auditWriter.append(outcome.tenantId(), null, "login.failed", "user", request.username(), "failure",
                httpRequest.getRemoteAddr(), httpRequest.getHeader("User-Agent"), traceId,
                Map.of("tenantCode", nullSafe(request.tenantCode())));
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new LoginResponse(null, null, null));
        }

        var user = outcome.user();
        HttpSession existing = httpRequest.getSession(false);
        if (existing != null) {
            existing.invalidate();
        }
        HttpSession session = httpRequest.getSession(true);
        session.setAttribute(TenantContext.TENANT_ID, outcome.tenantId());
        session.setAttribute(TenantContext.USER_ID, user.id());

        var authentication = UsernamePasswordAuthenticationToken.authenticated(
            user.username(), null, List.of(new SimpleGrantedAuthority("ROLE_AUTHENTICATED")));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);

        auditWriter.append(outcome.tenantId(), user.id(), "login.succeeded", "user", user.id().toString(), "success",
            httpRequest.getRemoteAddr(), httpRequest.getHeader("User-Agent"), traceId,
            Map.of("username", user.username()));

        return ResponseEntity.ok(new LoginResponse(user.id(), outcome.tenantId(), user.displayName()));
    }

    @PostMapping("/api/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest httpRequest) {
        UUID tenantId = TenantContext.currentTenantId().orElse(null);
        UUID userId = TenantContext.currentUserId().orElse(null);
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        auditWriter.append(tenantId, userId, "logout", "user", userId == null ? null : userId.toString(), "success",
            httpRequest.getRemoteAddr(), httpRequest.getHeader("User-Agent"), UUID.randomUUID().toString(), Map.of());
    }

    @GetMapping("/api/auth/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }

    @GetMapping("/api/me")
    public MeResponse me() {
        UUID tenantId = TenantContext.requireTenantId();
        UUID userId = TenantContext.requireUserId();
        return tenantTransaction.execute(() -> {
            String displayName = jdbc.sql(
                    "select display_name from app_user where tenant_id = :tenant and id = :user")
                .param("tenant", tenantId)
                .param("user", userId)
                .query(String.class)
                .single();
            List<String> roles = jdbc.sql("""
                    select r.code from user_role ur
                    join app_role r on r.id = ur.role_id and r.tenant_id = ur.tenant_id
                    where ur.user_id = :user
                    order by r.code
                    """)
                .param("user", userId)
                .query(String.class)
                .list();
            List<String> stores = jdbc.sql("""
                    select s.code from user_store_scope uss
                    join store s on s.id = uss.store_id and s.tenant_id = uss.tenant_id
                    where uss.user_id = :user
                    order by s.code
                    """)
                .param("user", userId)
                .query(String.class)
                .list();
            List<String> categories = jdbc.sql("""
                    select c.code from user_category_scope ucs
                    join category c on c.id = ucs.category_id and c.tenant_id = ucs.tenant_id
                    where ucs.user_id = :user
                    order by c.code
                    """)
                .param("user", userId)
                .query(String.class)
                .list();
            return new MeResponse(tenantId, userId, displayName, roles, new ScopeSummary(stores, categories));
        });
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    public record LoginRequest(String tenantCode, String username, String password) {
    }

    public record LoginResponse(UUID userId, UUID tenantId, String displayName) {
    }

    public record MeResponse(UUID tenantId, UUID userId, String displayName, List<String> roles,
                             ScopeSummary scope) {
    }

    public record ScopeSummary(List<String> stores, List<String> categories) {
    }
}
