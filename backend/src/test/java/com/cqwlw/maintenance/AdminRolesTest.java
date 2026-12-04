package com.cqwlw.maintenance;

import com.cqwlw.maintenance.auth.AdminRoles;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 管理端角色矩阵：LEADER 只读； */
class AdminRolesTest {

    @Test
    void adminConsoleLoginWhitelist() {
        assertFalse(AdminRoles.canUseAdminConsole("WORKER"));
        assertFalse(AdminRoles.canUseAdminConsole(null));
    }

    @Test
    void assignableRolesForEmployeeArchive() {
        assertTrue(AdminRoles.assignable("WORKER"));
        assertTrue(AdminRoles.assignable("LEADER"));
        assertTrue(AdminRoles.assignable("ADMIN"));
        assertTrue(AdminRoles.assignable("SYS_ADMIN"));
        // 使用单位账号走小程序绑定，不允许管理端直接建档
        assertFalse(AdminRoles.assignable("UNIT_ADMIN"));
    }
}
