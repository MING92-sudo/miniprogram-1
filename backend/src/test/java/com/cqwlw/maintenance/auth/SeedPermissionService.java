package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.entity.SysCapability;
import com.cqwlw.maintenance.entity.SysConfig;
import com.cqwlw.maintenance.entity.SysRoleCapability;
import com.cqwlw.maintenance.entity.SysRoleDef;
import com.cqwlw.maintenance.mapper.SysCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysConfigMapper;
import com.cqwlw.maintenance.mapper.SysRoleCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysRoleDefMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 测试夹具：从 V87 种子加载真实授权，避免依赖已删除的静态矩阵。 */
public final class SeedPermissionService {

    private static final Pattern GRANT =
            Pattern.compile("\\('([A-Z_]+)',\\s*'([a-z][a-z_]*:[a-z][a-z_]*)',\\s*'([YC])'\\)");

    private static PermissionService cached;

    private SeedPermissionService() {
    }

    public static synchronized PermissionService create() {
        if (cached == null) {
            cached = build();
        }
        return cached;
    }

    private static PermissionService build() {
        List<SysRoleCapability> grants = grants();
        SysRoleDefMapper roleMapper = mock(SysRoleDefMapper.class);
        SysCapabilityMapper capabilityMapper = mock(SysCapabilityMapper.class);
        SysRoleCapabilityMapper grantMapper = mock(SysRoleCapabilityMapper.class);
        SysConfigMapper configMapper = mock(SysConfigMapper.class);
        when(roleMapper.selectList(isNull())).thenReturn(roles());
        when(capabilityMapper.selectList(isNull())).thenReturn(capabilities());
        when(grantMapper.selectList(isNull())).thenReturn(grants);
        when(configMapper.selectOne(any())).thenReturn(config());
        PermissionCatalogService service = new PermissionCatalogService(
                roleMapper, capabilityMapper, grantMapper, configMapper);
        service.load();
        return service;
    }

    private static List<SysRoleDef> roles() {
        List<SysRoleDef> rows = new ArrayList<>();
        int sort = 0;
        for (String code : RoleCatalog.canonicalCodes()) {
            SysRoleDef role = new SysRoleDef();
            role.roleCode = code;
            role.name = code;
            role.department = RoleCatalog.departmentOf(code);
            role.principalType = RoleCatalog.principalTypeOf(code).name();
            role.adminConsole = RoleCatalog.canUseAdminConsole(code) ? 1 : 0;
            role.builtin = RoleCatalog.PLATFORM_ADMIN.equals(code) ? 1 : 0;
            role.status = 1;
            role.sort = sort++;
            rows.add(role);
        }
        return rows;
    }

    private static List<SysCapability> capabilities() {
        List<String> codes = new ArrayList<>(PermissionMatrix.canonicalCapabilities());
        codes.add(PermissionMatrix.CONSOLE_READ);
        codes.add(PermissionMatrix.CONSOLE_WRITE);
        List<SysCapability> rows = new ArrayList<>();
        int sort = 0;
        for (String code : codes) {
            SysCapability capability = new SysCapability();
            capability.code = code;
            capability.module = code.split(":")[0];
            capability.name = code;
            capability.access = "ACTION";
            capability.status = 1;
            capability.sort = sort++;
            rows.add(capability);
        }
        return rows;
    }

    private static List<SysRoleCapability> grants() {
        Path seed = Paths.get("src/main/resources/db/migration/V87__rbac_db_source.sql");
        try {
            String sql = Files.readString(seed);
            Matcher matcher = GRANT.matcher(sql);
            List<SysRoleCapability> rows = new ArrayList<>();
            while (matcher.find()) {
                SysRoleCapability grant = new SysRoleCapability();
                grant.roleCode = matcher.group(1);
                grant.capCode = matcher.group(2);
                grant.state = matcher.group(3);
                rows.add(grant);
            }
            return rows;
        } catch (Exception e) {
            throw new IllegalStateException("读取 V87 权限种子失败", e);
        }
    }

    private static SysConfig config() {
        SysConfig config = new SysConfig();
        config.cfgKey = "permission.version";
        config.cfgValue = "1";
        return config;
    }
}
