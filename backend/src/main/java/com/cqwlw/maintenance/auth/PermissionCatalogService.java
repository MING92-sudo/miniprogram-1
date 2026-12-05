package com.cqwlw.maintenance.auth;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.SysCapability;
import com.cqwlw.maintenance.entity.SysConfig;
import com.cqwlw.maintenance.entity.SysRoleCapability;
import com.cqwlw.maintenance.entity.SysRoleDef;
import com.cqwlw.maintenance.mapper.SysCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysConfigMapper;
import com.cqwlw.maintenance.mapper.SysRoleCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysRoleDefMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 从 sys_role / sys_capability / sys_role_capability 加载三态快照；本阶段不替换运行时判定。 */
@Service
public class PermissionCatalogService implements PermissionService {

    private final SysRoleDefMapper roleMapper;
    private final SysCapabilityMapper capabilityMapper;
    private final SysRoleCapabilityMapper grantMapper;
    private final SysConfigMapper configMapper;
    private final String source;
    private final boolean assertStatic;

    private volatile Snapshot snapshot;
    private volatile String loadedVersion = "0";

    public PermissionCatalogService(SysRoleDefMapper roleMapper, SysCapabilityMapper capabilityMapper,
                                    SysRoleCapabilityMapper grantMapper, SysConfigMapper configMapper,
                                    @Value("${app.rbac.source:db}") String source,
                                    @Value("${app.rbac.assert-static:false}") boolean assertStatic) {
        this.roleMapper = roleMapper;
        this.capabilityMapper = capabilityMapper;
        this.grantMapper = grantMapper;
        this.configMapper = configMapper;
        this.source = source;
        this.assertStatic = assertStatic;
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
        if (assertStatic) {
            Set<String> dbRoles = new java.util.HashSet<>();
            for (RoleDef role : roles) {
                dbRoles.add(role.code());
            }
            if (!dbRoles.equals(RoleCatalog.canonicalCodes())) {
                throw new IllegalStateException("角色目录与静态不一致: db=" + dbRoles
                        + " static=" + RoleCatalog.canonicalCodes());
            }
            Set<String> expectedCaps = new java.util.HashSet<>(PermissionMatrix.canonicalCapabilities());
            expectedCaps.add(PermissionMatrix.CONSOLE_READ);
            expectedCaps.add(PermissionMatrix.CONSOLE_WRITE);
            if (!states.keySet().equals(expectedCaps)) {
                throw new IllegalStateException("能力目录与静态不一致: db=" + states.keySet()
                        + " static=" + expectedCaps);
            }
            StaticPermissionService statics = new StaticPermissionService();
            for (RoleDef role : roles) {
                for (String code : states.keySet()) {
                    PermissionMatrix.TriState expected = statics.state(role.code(), code);
                    PermissionMatrix.TriState actual = states.get(code)
                            .getOrDefault(role.code(), PermissionMatrix.TriState.DENY);
                    if (expected != actual) {
                        throw new IllegalStateException("DB 与静态矩阵不一致: " + role.code() + "/" + code
                                + " db=" + actual + " static=" + expected);
                    }
                }
            }
        }

        Map<String, Map<String, PermissionMatrix.TriState>> immutable = new LinkedHashMap<>();
        states.forEach((code, row) -> immutable.put(code, Map.copyOf(row)));
        loadedVersion = readVersion();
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

    public boolean isLoaded() {
        return snapshot != null;
    }

    /** 保存某角色的全量三态（未提供的码视为 DENY）；事务内重载，校验失败回滚。 */
    @Transactional
    public Snapshot updateRoleCapabilities(String roleCode, Map<String, String> states, String actor) {
        Snapshot current = snapshot();
        RoleDef role = current.roles().stream().filter(r -> r.code().equals(roleCode)).findFirst()
                .orElseThrow(() -> new BizException(422, "角色不存在: " + roleCode));
        if (role.builtin() || RoleCatalog.PLATFORM_ADMIN.equals(roleCode)) {
            throw new BizException(403, "内置角色不可编辑: " + roleCode);
        }
        Map<String, String> normalized = new LinkedHashMap<>();
        if (states != null) {
            for (Map.Entry<String, String> entry : states.entrySet()) {
                String code = entry.getKey();
                if (!current.states().containsKey(code)) {
                    throw new BizException(422, "未知权限码: " + code);
                }
                String state = entry.getValue() == null ? "DENY" : entry.getValue().trim().toUpperCase();
                if (!"Y".equals(state) && !"C".equals(state) && !"DENY".equals(state)) {
                    throw new BizException(422, "非法三态: " + code + "=" + entry.getValue());
                }
                if (!"DENY".equals(state)) {
                    normalized.put(code, state);
                }
            }
        }
        grantMapper.deleteByRole(roleCode);
        for (Map.Entry<String, String> entry : normalized.entrySet()) {
            grantMapper.insertGrant(roleCode, entry.getKey(), entry.getValue());
        }
        bumpVersion(actor);
        return load();
    }

    private void bumpVersion(String actor) {
        SysConfig config = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>()
                .eq(SysConfig::getCfgKey, "permission.version").last("LIMIT 1"));
        if (config == null) {
            throw new IllegalStateException("缺少 permission.version");
        }
        int currentVersion;
        try {
            currentVersion = Integer.parseInt(config.cfgValue);
        } catch (RuntimeException e) {
            currentVersion = 0;
        }
        config.cfgValue = String.valueOf(currentVersion + 1);
        config.updatedBy = actor == null || actor.isBlank() ? "system" : actor;
        config.updatedAt = TimeUtil.now();
        configMapper.updateById(config);
    }

    public List<RoleDef> roles() {
        return snapshot().roles();
    }

    @Override
    public List<String> capabilities() {
        return snapshot().capabilities().stream().map(CapabilityDef::code).toList();
    }

    public List<CapabilityDef> capabilityDefs() {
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

    @Scheduled(fixedDelay = 10_000)
    public void refreshIfVersionChanged() {
        if (!"db".equals(source) || snapshot == null) {
            return;
        }
        String current = readVersion();
        if (!Objects.equals(current, loadedVersion)) {
            load();
        }
    }

    String loadedVersion() {
        return loadedVersion;
    }

    private String readVersion() {
        SysConfig config = configMapper.selectOne(new LambdaQueryWrapper<SysConfig>()
                .eq(SysConfig::getCfgKey, "permission.version")
                .last("LIMIT 1"));
        return config == null || config.cfgValue == null || config.cfgValue.isBlank() ? "0" : config.cfgValue;
    }
}
