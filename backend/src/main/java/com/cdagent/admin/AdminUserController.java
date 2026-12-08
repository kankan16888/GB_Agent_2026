package com.cdagent.admin;

import com.cdagent.auth.PermissionCode;
import com.cdagent.auth.RequirePermission;
import com.cdagent.tenant.TenantContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/users")
@RequirePermission(PermissionCode.USER_MANAGE)
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    public List<AdminUserService.UserSummary> list() {
        return adminUserService.list(TenantContext.requireTenantId());
    }

    @GetMapping("/scope-options")
    public AdminUserService.ScopeOptions scopeOptions() {
        return adminUserService.scopeOptions(TenantContext.requireTenantId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminUserService.UserSummary create(@RequestBody CreateUserRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        UUID actorId = TenantContext.requireUserId();
        return adminUserService.create(tenantId, actorId, new AdminUserService.CreateCommand(
            request.username(), request.displayName(), request.password(),
            request.roleCodes(), request.storeCodes(), request.categoryCodes()));
    }

    @PutMapping("/{id}/roles")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateRoles(@PathVariable UUID id, @RequestBody RoleCodesRequest request) {
        adminUserService.updateRoles(TenantContext.requireTenantId(), TenantContext.requireUserId(), id,
            request.roleCodes());
    }

    @PutMapping("/{id}/scope")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateScope(@PathVariable UUID id, @RequestBody ScopeRequest request) {
        adminUserService.updateScope(TenantContext.requireTenantId(), TenantContext.requireUserId(), id,
            request.storeCodes(), request.categoryCodes());
    }

    @PostMapping("/{id}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable UUID id, @RequestBody PasswordRequest request) {
        adminUserService.resetPassword(TenantContext.requireTenantId(), TenantContext.requireUserId(), id,
            request.password());
    }

    @PostMapping("/{id}/disable")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disable(@PathVariable UUID id) {
        adminUserService.disable(TenantContext.requireTenantId(), TenantContext.requireUserId(), id);
    }

    public record CreateUserRequest(String username, String displayName, String password,
                                    List<String> roleCodes, List<String> storeCodes, List<String> categoryCodes) {
    }

    public record RoleCodesRequest(List<String> roleCodes) {
    }

    public record ScopeRequest(List<String> storeCodes, List<String> categoryCodes) {
    }

    public record PasswordRequest(String password) {
    }
}
