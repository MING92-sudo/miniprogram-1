package com.cqwlw.maintenance.auth;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Set;

/** 请求角色读取；判定统一走 PermissionInterceptor / PermissionService。 */
public final class MultiRoleGate {

    private MultiRoleGate() {
    }

    @SuppressWarnings("unchecked")
    public static Set<String> roles(HttpServletRequest request) {
        Object attr = request.getAttribute(AuthInterceptor.ATTR_ROLES);
        if (attr instanceof Set<?> set && !set.isEmpty()) {
            return (Set<String>) set;
        }
        Object single = request.getAttribute(AuthInterceptor.ATTR_ROLE);
        return single == null ? Set.of() : Set.of(String.valueOf(single));
    }
}
