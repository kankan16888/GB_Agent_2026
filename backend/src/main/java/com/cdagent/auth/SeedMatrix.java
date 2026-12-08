package com.cdagent.auth;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 设计 15.2 权限矩阵的代码镜像。V2__seed.sql 必须与此保持一致。
 */
public final class SeedMatrix {

    private static final Map<RoleCode, Set<PermissionCode>> MATRIX = Map.of(
        RoleCode.STORE_MANAGER, EnumSet.of(
            PermissionCode.SESSION_CREATE,
            PermissionCode.ARTIFACT_VIEW_OWN,
            PermissionCode.ARTIFACT_EXPORT,
            PermissionCode.SHARE_ARTIFACT),
        RoleCode.REGIONAL_MANAGER, EnumSet.of(
            PermissionCode.SESSION_CREATE,
            PermissionCode.ARTIFACT_VIEW_OWN,
            PermissionCode.ARTIFACT_VIEW_SCOPE,
            PermissionCode.ARTIFACT_EXPORT,
            PermissionCode.SHARE_ARTIFACT,
            PermissionCode.COST_VIEW),
        RoleCode.MERCHANDISE_MANAGER, EnumSet.of(
            PermissionCode.SESSION_CREATE,
            PermissionCode.ARTIFACT_VIEW_OWN,
            PermissionCode.ARTIFACT_VIEW_SCOPE,
            PermissionCode.ARTIFACT_EXPORT,
            PermissionCode.TEMPLATE_UPLOAD,
            PermissionCode.TEMPLATE_MANAGE,
            PermissionCode.SHARE_ARTIFACT,
            PermissionCode.COST_VIEW),
        RoleCode.MERCHANDISE_SPECIALIST, EnumSet.of(
            PermissionCode.SESSION_CREATE,
            PermissionCode.ARTIFACT_VIEW_OWN,
            PermissionCode.ARTIFACT_VIEW_SCOPE,
            PermissionCode.ARTIFACT_EXPORT,
            PermissionCode.SHARE_ARTIFACT),
        RoleCode.TENANT_ADMIN, EnumSet.allOf(PermissionCode.class)
    );

    private SeedMatrix() {
    }

    public static boolean roleHas(RoleCode role, PermissionCode permission) {
        return MATRIX.getOrDefault(role, Set.of()).contains(permission);
    }
}
