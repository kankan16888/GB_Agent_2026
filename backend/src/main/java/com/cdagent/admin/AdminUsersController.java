package com.cdagent.admin;

import com.cdagent.auth.PermissionCode;
import com.cdagent.auth.RequirePermission;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 管理端用户接口占位，T8 补齐页面；当前用于验证权限拦截。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminUsersController {

    @GetMapping("/users")
    @RequirePermission(PermissionCode.USER_MANAGE)
    public List<Object> listUsers() {
        return List.of();
    }
}
