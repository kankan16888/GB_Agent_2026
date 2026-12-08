package com.cdagent.auth;

public enum RoleCode {
    STORE_MANAGER("store_manager"),
    REGIONAL_MANAGER("regional_manager"),
    MERCHANDISE_MANAGER("merchandise_manager"),
    MERCHANDISE_SPECIALIST("merchandise_specialist"),
    TENANT_ADMIN("tenant_admin");

    private final String code;

    RoleCode(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
