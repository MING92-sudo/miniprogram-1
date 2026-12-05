package com.cqwlw.maintenance;

import com.cqwlw.maintenance.auth.AdminRoles;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 管理端角色矩阵：LEADER 只读； */
class AdminRolesTest {

    @Test
    void adminConsoleLoginWhitelist() {
        assertFalse(AdminRoles.canUseAdminConsole("MAINT_TECH"));
        assertFalse(AdminRoles.canUseAdminConsole(null));
    }

    @Test
    void assignableRolesForEmployeeArchive() {
        assertTrue(AdminRoles.assignable("MAINT_TECH"));
        assertTrue(AdminRoles.assignable("LEADER"));
        assertTrue(AdminRoles.assignable("PLATFORM_ADMIN"));
        assertTrue(AdminRoles.assignable("PLATFORM_ADMIN"));
        // 使用单位账号走小程序绑定，不允许管理端直接建档
        assertFalse(AdminRoles.assignable("CLIENT_ADMIN"));
    }
}
