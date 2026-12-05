package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.common.BizException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 过渡实现：以静态三态矩阵为准，console:* 由管理端登录口径推导。 */
public class StaticPermissionService implements PermissionService {

    @Override
    public void require(Set<String> roles, String code, boolean write) {
        for (String role : roles == null ? Set.<String>of() : roles) {
            PermissionMatrix.TriState state = state(role, code);
            if (state == PermissionMatrix.TriState.Y
                    || (!write && state == PermissionMatrix.TriState.C)) {
                return;
            }
        }
        throw new BizException(403, "无权限: " + code);
    }

    @Override
    public PermissionMatrix.TriState state(String role, String code) {
        if ("console:read".equals(code)) {
            if (RoleCatalog.isPlatformRole(role)) {
                return PermissionMatrix.TriState.Y;
            }
            return RoleCatalog.canUseAdminConsole(role)
                    ? PermissionMatrix.TriState.C : PermissionMatrix.TriState.DENY;
        }
        if ("console:write".equals(code)) {
            return RoleCatalog.isPlatformRole(role)
                    ? PermissionMatrix.TriState.Y : PermissionMatrix.TriState.DENY;
        }
        return PermissionMatrix.state(role, code);
    }

    @Override
    public List<String> capabilities() {
        List<String> codes = new ArrayList<>(PermissionMatrix.canonicalCapabilities());
        codes.add(PermissionMatrix.CONSOLE_READ);
        codes.add(PermissionMatrix.CONSOLE_WRITE);
        return codes;
    }
}
