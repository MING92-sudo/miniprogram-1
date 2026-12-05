package com.cqwlw.maintenance.auth;

/** 管理端角色口径：只认 13 个规范角色码。 */
public final class AdminRoles {

    public static final String MAINT_TECH = RoleCatalog.MAINT_TECH;
    public static final String LEADER = RoleCatalog.LEADER;
    public static final String CLIENT_ADMIN = RoleCatalog.CLIENT_ADMIN;
    public static final String PLATFORM_ADMIN = RoleCatalog.PLATFORM_ADMIN;

    private AdminRoles() {
    }

    /** 登录接口 client=admin 时允许签发管理端会话的角色 */
    public static boolean canUseAdminConsole(String role) {
        return RoleCatalog.canUseAdminConsole(role);
    }

    public static boolean assignable(String role) {
        return RoleCatalog.assignable(role);
    }

    public static boolean known(String role) {
        return RoleCatalog.known(role);
    }
}
