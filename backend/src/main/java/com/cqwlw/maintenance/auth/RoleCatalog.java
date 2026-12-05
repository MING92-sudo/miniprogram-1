package com.cqwlw.maintenance.auth;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只做静态映射，不做鉴权判定（判定见 {@link PermissionMatrix}）；只认 13 个规范角色码。 */
public final class RoleCatalog {

    public static final String PLATFORM = "PLATFORM";
    public static final String INSTALL = "INSTALL";
    public static final String MAINT = "MAINT";
    public static final String UNIT = "UNIT";

    public static final String PLATFORM_ADMIN = "PLATFORM_ADMIN";
    public static final String INST_MGR = "INST_MGR";
    public static final String INST_PM = "INST_PM";
    public static final String INST_CLERK = "INST_CLERK";
    public static final String INSTALLER = "INSTALLER";
    public static final String MAINT_MGR = "MAINT_MGR";
    public static final String MAINT_SUP = "MAINT_SUP";
    public static final String LEADER = "LEADER";
    public static final String MAINT_TECH = "MAINT_TECH";
    public static final String MAINT_BIZ = "MAINT_BIZ";
    public static final String MAINT_QUALITY = "MAINT_QUALITY";
    public static final String CLIENT_ADMIN = "CLIENT_ADMIN";
    public static final String CLIENT_SIGNER = "CLIENT_SIGNER";

    /** parentRole 仅用于展示，不参与鉴权。 */
    public record Role(String code, String department, String name, boolean adminConsole, String parentRole) {
    }

    public enum PrincipalType {
        EMPLOYEE, CUSTOMER
    }

    private static final Map<String, Role> CANONICAL = new LinkedHashMap<>();

    static {
        CANONICAL.put(PLATFORM_ADMIN, new Role(PLATFORM_ADMIN, PLATFORM, "平台管理员", true, null));
        CANONICAL.put(INST_MGR, new Role(INST_MGR, INSTALL, "安装部主管", true, null));
        CANONICAL.put(INST_PM, new Role(INST_PM, INSTALL, "安装部项目负责人", true, INST_MGR));
        CANONICAL.put(INST_CLERK, new Role(INST_CLERK, INSTALL, "安装部资料员", true, INST_MGR));
        CANONICAL.put(INSTALLER, new Role(INSTALLER, INSTALL, "安装员", false, INST_MGR));
        CANONICAL.put(MAINT_MGR, new Role(MAINT_MGR, MAINT, "维保部经理", true, null));
        CANONICAL.put(MAINT_SUP, new Role(MAINT_SUP, MAINT, "维保主管", true, MAINT_MGR));
        CANONICAL.put(LEADER, new Role(LEADER, MAINT, "维保班组长", true, MAINT_SUP));
        CANONICAL.put(MAINT_TECH, new Role(MAINT_TECH, MAINT, "维保人员", false, MAINT_SUP));
        CANONICAL.put(MAINT_BIZ, new Role(MAINT_BIZ, MAINT, "维保商务", true, MAINT_MGR));
        CANONICAL.put(MAINT_QUALITY, new Role(MAINT_QUALITY, MAINT, "维保质量负责人", true, MAINT_MGR));
        CANONICAL.put(CLIENT_ADMIN, new Role(CLIENT_ADMIN, null, "使用单位管理员", false, null));
        CANONICAL.put(CLIENT_SIGNER, new Role(CLIENT_SIGNER, null, "使用单位签字人", false, null));
    }

    private RoleCatalog() {
    }

    /** 角色定义；未知角色返回 null。 */
    public static Role role(String role) {
        return role == null ? null : CANONICAL.get(role);
    }

    public static Set<String> codes() {
        return CANONICAL.keySet();
    }

    /** 仅规范码原样返回；旧码/未知码返回 null（旧 token 已由 scope_version 失效）。 */
    public static String canonical(String anyCode) {
        return anyCode != null && CANONICAL.containsKey(anyCode) ? anyCode : null;
    }

    public static Set<String> canonicalCodes() {
        return Collections.unmodifiableSet(CANONICAL.keySet());
    }

    /** 规范角色 record；未知返回 null。 */
    public static Role canonicalRole(String anyCode) {
        String code = canonical(anyCode);
        return code == null ? null : CANONICAL.get(code);
    }

    public static String departmentOf(String role) {
        Role r = canonicalRole(role);
        return r == null ? null : r.department();
    }

    public static String nameOf(String role) {
        Role r = canonicalRole(role);
        return r == null ? null : r.name();
    }

    /** 平台层（跨部门全权）：唯一全权角色 PLATFORM_ADMIN。 */
    public static boolean isPlatformRole(String role) {
        return PLATFORM_ADMIN.equals(canonical(role));
    }

    /** 管理端是否可登录。 */
    public static boolean canUseAdminConsole(String role) {
        Role r = canonicalRole(role);
        return r != null && r.adminConsole();
    }

    public static boolean known(String role) {
        return canonical(role) != null;
    }

    /** 建档可分配的角色（管理端「新建人员」判定）：仅员工主体。 */
    public static boolean assignable(String role) {
        return principalTypeOf(role) == PrincipalType.EMPLOYEE;
    }

    public static List<Role> assignableRoles() {
        return CANONICAL.values().stream()
                .filter(r -> principalTypeOf(r.code()) == PrincipalType.EMPLOYEE)
                .toList();
    }

    public static String departmentName(String department) {
        if (department == null) {
            return "";
        }
        return switch (department) {
            case PLATFORM -> "平台层";
            case INSTALL -> "安装部";
            case MAINT -> "维保部";
            case UNIT -> "使用单位";
            default -> department;
        };
    }

    public static PrincipalType principalTypeOf(String anyCode) {
        String code = canonical(anyCode);
        if (code == null) {
            return null;
        }
        return CLIENT_ADMIN.equals(code) || CLIENT_SIGNER.equals(code)
                ? PrincipalType.CUSTOMER : PrincipalType.EMPLOYEE;
    }

    /** 判定必须走本方法/主角色集，不得用 department 字面量。 */
    public static boolean isCustomerPrincipal(Collection<String> anyCodes) {
        if (anyCodes == null || anyCodes.isEmpty()) {
            return false;
        }
        for (String code : anyCodes) {
            if (principalTypeOf(code) != PrincipalType.CUSTOMER) {
                return false;
            }
        }
        return true;
    }

    public static boolean sameDepartmentAssignable(String roleA, String roleB) {
        Role a = canonicalRole(roleA);
        Role b = canonicalRole(roleB);
        return a != null && b != null && java.util.Objects.equals(a.department(), b.department());
    }
}
