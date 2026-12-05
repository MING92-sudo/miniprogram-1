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

/** 从 sys_role / sys_capability / sys_role_capability 加载三态快照；运行时唯一判定源。 */
@Service
public class PermissionCatalogService implements PermissionService {

    private final SysRoleDefMapper roleMapper;
    private final SysCapabilityMapper capabilityMapper;
    private final SysRoleCapabilityMapper grantMapper;
    private final SysConfigMapper configMapper;
    /** 权限矩阵变更审计（setter 注入，避免既有单测构造器改动）。 */
    private com.cqwlw.maintenance.service.AuditLogService auditLogService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAuditLogService(com.cqwlw.maintenance.service.AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
    }

    private volatile Snapshot snapshot;
    private volatile String loadedVersion = "0";

    public PermissionCatalogService(SysRoleDefMapper roleMapper, SysCapabilityMapper capabilityMapper,
                                    SysRoleCapabilityMapper grantMapper, SysConfigMapper configMapper) {
        this.roleMapper = roleMapper;
        this.capabilityMapper = capabilityMapper;
        this.grantMapper = grantMapper;
        this.configMapper = configMapper;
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
        return updateRoleCapabilities(roleCode, states, actor, null);
    }

    @Transactional
    public Snapshot updateRoleCapabilities(String roleCode, Map<String, String> states, String actor,
                                           String actorRole) {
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
        Map<String, String> before = roleStates(current, roleCode);
        grantMapper.deleteByRole(roleCode);
        for (Map.Entry<String, String> entry : normalized.entrySet()) {
            grantMapper.insertGrant(roleCode, entry.getKey(), entry.getValue());
        }
        bumpVersion(actor);
        Snapshot loaded = load();
        Map<String, String> after = roleStates(loaded, roleCode);
        audit(roleCode, actor, actorRole, before, after);
        return loaded;
    }

    private static Map<String, String> roleStates(Snapshot snapshot, String roleCode) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, PermissionMatrix.TriState>> row : snapshot.states().entrySet()) {
            PermissionMatrix.TriState state = row.getValue().get(roleCode);
            if (state != null && state != PermissionMatrix.TriState.DENY) {
                out.put(row.getKey(), state.name());
            }
        }
        return out;
    }

    private void audit(String roleCode, String actor, String actorRole,
                       Map<String, String> before, Map<String, String> after) {
        if (auditLogService == null) {
            return;
        }
        String beforeJson = com.cqwlw.maintenance.util.JsonUtil.write(before);
        String afterJson = com.cqwlw.maintenance.util.JsonUtil.write(after);
        com.cqwlw.maintenance.entity.SysAuditLog entry = new com.cqwlw.maintenance.entity.SysAuditLog();
        entry.actorId = actor;
        entry.actorRole = actorRole;
        entry.action = "PERMISSION_MATRIX_UPDATE";
        entry.target = roleCode;
        entry.beforeSnap = beforeJson;
        entry.afterSnap = afterJson;
        entry.hashRef = sha256(beforeJson + "|" + afterJson + "|" + actor + "|" + roleCode);
        entry.result = "SUCCESS";
        auditLogService.append(entry);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            return null;
        }
    }

    private void bumpVersion(String actor) {
        int updated = configMapper.bumpPermissionVersion(
                actor == null || actor.isBlank() ? "system" : actor, TimeUtil.now());
        if (updated == 0) {
            throw new IllegalStateException("缺少 permission.version");
        }
    }

    public List<RoleDef> roles() {
        return snapshot().roles();
    }

    /** 管理端登录白名单唯一来源：sys_role.admin_console；快照未加载时回退静态目录。 */
    public boolean canUseAdminConsole(String roleCode) {
        String canonical = RoleCatalog.canonical(roleCode);
        Snapshot current = snapshot;
        if (canonical == null || current == null) {
            return RoleCatalog.canUseAdminConsole(roleCode);
        }
        for (RoleDef role : current.roles()) {
            if (role.code().equals(canonical)) {
                return role.adminConsole();
            }
        }
        return false;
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
        if (snapshot == null) {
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
