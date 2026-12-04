package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.SysCapability;
import com.cqwlw.maintenance.entity.SysRoleCapability;
import com.cqwlw.maintenance.entity.SysRoleDef;
import com.cqwlw.maintenance.mapper.SysCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysRoleCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysRoleDefMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 从 sys_role / sys_capability / sys_role_capability 加载三态快照；本阶段不替换运行时判定。 */
@Service
public class PermissionCatalogService {

    private final SysRoleDefMapper roleMapper;
    private final SysCapabilityMapper capabilityMapper;
    private final SysRoleCapabilityMapper grantMapper;

    private volatile Snapshot snapshot;

    public PermissionCatalogService(SysRoleDefMapper roleMapper, SysCapabilityMapper capabilityMapper,
                                    SysRoleCapabilityMapper grantMapper) {
        this.roleMapper = roleMapper;
        this.capabilityMapper = capabilityMapper;
        this.grantMapper = grantMapper;
    }

    public record RoleDef(String code, String name, String department, String principalType,
                          boolean adminConsole, String parentRole, boolean builtin) {
    }

    public record CapabilityDef(String code, String module, String name, String access) {
    }

    public record Snapshot(List<RoleDef> roles, List<CapabilityDef> capabilities,
                           Map<String, Map<String, PermissionMatrix.TriState>> states) {
    }

    public Snapshot load() {
        List<SysRoleDef> roleRows = roleMapper.selectList(null).stream()
                .filter(r -> r.status == null || r.status == 1)
                .sorted(Comparator.comparing((SysRoleDef r) -> r.sort == null ? 0 : r.sort)
                        .thenComparing(r -> r.roleCode))
                .toList();
        List<SysCapability> capRows = capabilityMapper.selectList(null).stream()
                .filter(c -> c.status == null || c.status == 1)
                .sorted(Comparator.comparing((SysCapability c) -> c.sort == null ? 0 : c.sort)
                        .thenComparing(c -> c.code))
                .toList();
        if (roleRows.isEmpty() || capRows.isEmpty()) {
            throw new IllegalStateException("权限目录为空：sys_role 或 sys_capability 无启用行");
        }

        List<RoleDef> roles = new ArrayList<>();
        Set<String> roleCodes = new java.util.LinkedHashSet<>();
        for (SysRoleDef r : roleRows) {
            if (!roleCodes.add(r.roleCode)) {
                throw new IllegalStateException("角色码重复: " + r.roleCode);
            }
            roles.add(new RoleDef(r.roleCode, r.name, r.department, r.principalType,
                    r.adminConsole != null && r.adminConsole == 1, r.parentRole,
                    r.builtin != null && r.builtin == 1));
        }

        List<CapabilityDef> capabilities = new ArrayList<>();
        Map<String, Map<String, PermissionMatrix.TriState>> states = new LinkedHashMap<>();
        for (SysCapability c : capRows) {
            if (states.containsKey(c.code)) {
                throw new IllegalStateException("能力码重复: " + c.code);
            }
            capabilities.add(new CapabilityDef(c.code, c.module, c.name, c.access));
            states.put(c.code, new LinkedHashMap<>());
        }
        if (!states.containsKey(PermissionMatrix.CONSOLE_READ)
                || !states.containsKey(PermissionMatrix.CONSOLE_WRITE)) {
            throw new IllegalStateException("能力目录缺少 console:read / console:write");
        }

        for (SysRoleCapability g : grantMapper.selectList(null)) {
            if (!roleCodes.contains(g.roleCode)) {
                throw new IllegalStateException("授权引用未知角色: " + g.roleCode);
            }
            Map<String, PermissionMatrix.TriState> row = states.get(g.capCode);
            if (row == null) {
                throw new IllegalStateException("授权引用未知能力: " + g.capCode);
            }
            PermissionMatrix.TriState state = switch (String.valueOf(g.state)) {
                case "Y" -> PermissionMatrix.TriState.Y;
                case "C" -> PermissionMatrix.TriState.C;
                default -> throw new IllegalStateException("非法三态: " + g.roleCode + "/" + g.capCode + "=" + g.state);
            };
            row.put(g.roleCode, state);
        }

        for (Map.Entry<String, Map<String, PermissionMatrix.TriState>> entry : states.entrySet()) {
            if (entry.getValue().isEmpty()) {
                throw new IllegalStateException("能力无持有者: " + entry.getKey());
            }
        }
        if (!roleCodes.contains("PLATFORM_ADMIN")) {
            throw new IllegalStateException("缺少 PLATFORM_ADMIN 角色");
        }
        for (String code : states.keySet()) {
            if (states.get(code).get("PLATFORM_ADMIN") != PermissionMatrix.TriState.Y) {
                throw new IllegalStateException("PLATFORM_ADMIN 必须对能力为 Y: " + code);
            }
        }

        Map<String, Map<String, PermissionMatrix.TriState>> immutable = new LinkedHashMap<>();
        states.forEach((code, row) -> immutable.put(code, Map.copyOf(row)));
        Snapshot loaded = new Snapshot(List.copyOf(roles), List.copyOf(capabilities), Map.copyOf(immutable));
        snapshot = loaded;
        return loaded;
    }

    public Snapshot snapshot() {
        Snapshot current = snapshot;
        if (current == null) {
            throw new IllegalStateException("权限目录未加载");
        }
        return current;
    }

    public List<RoleDef> roles() {
        return snapshot().roles();
    }

    public List<CapabilityDef> capabilities() {
        return snapshot().capabilities();
    }

    public PermissionMatrix.TriState state(String role, String code) {
        Map<String, PermissionMatrix.TriState> row = snapshot().states().get(code);
        if (row == null) {
            throw new IllegalArgumentException("未知权限码: " + code);
        }
        String canonical = RoleCatalog.canonical(role);
        return canonical == null ? PermissionMatrix.TriState.DENY
                : row.getOrDefault(canonical, PermissionMatrix.TriState.DENY);
    }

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
}
