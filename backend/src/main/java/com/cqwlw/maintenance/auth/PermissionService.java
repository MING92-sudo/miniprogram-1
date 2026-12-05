package com.cqwlw.maintenance.auth;

import java.util.List;
import java.util.Set;

/** 权限判定的唯一入口；实现可替换为静态矩阵或数据库快照。 */
public interface PermissionService {

    void require(Set<String> roles, String code, boolean write);

    PermissionMatrix.TriState state(String role, String code);

    List<String> capabilities();
}
