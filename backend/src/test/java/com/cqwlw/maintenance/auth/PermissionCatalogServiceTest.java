package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.SysCapability;
import com.cqwlw.maintenance.entity.SysConfig;
import com.cqwlw.maintenance.entity.SysRoleCapability;
import com.cqwlw.maintenance.entity.SysRoleDef;
import com.cqwlw.maintenance.mapper.SysCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysConfigMapper;
import com.cqwlw.maintenance.mapper.SysRoleCapabilityMapper;
import com.cqwlw.maintenance.mapper.SysRoleDefMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PermissionCatalogServiceTest {

    private List<SysRoleDef> roleRows;
    private List<SysCapability> capRows;
    private List<SysRoleCapability> grantRows;
    private SysRoleCapabilityMapper grantMapper;
    private SysConfigMapper configMapper;
    private PermissionCatalogService service;

    @BeforeEach
    void setUp() {
        roleRows = roleRows();
        capRows = capRows();
        grantRows = grantRows();
        SysRoleDefMapper roleMapper = mock(SysRoleDefMapper.class);
        SysCapabilityMapper capabilityMapper = mock(SysCapabilityMapper.class);
        grantMapper = mock(SysRoleCapabilityMapper.class);
        configMapper = mock(SysConfigMapper.class);
        when(roleMapper.selectList(isNull())).thenReturn(roleRows);
        when(capabilityMapper.selectList(isNull())).thenReturn(capRows);
        when(grantMapper.selectList(isNull())).thenReturn(grantRows);
        when(configMapper.selectOne(any())).thenReturn(config("1"));
        service = new PermissionCatalogService(roleMapper, capabilityMapper, grantMapper, configMapper);
    }

    @Test
    void requireSemantics() {
        service.load();
        service.require(java.util.Set.of("MAINT_TECH"), "handover:view", false);
        service.require(java.util.Set.of("MAINT_TECH"), "handover:view", true);
        service.require(java.util.Set.of("INST_CLERK"), "console:read", false);
        assertThrows(BizException.class,
                () -> service.require(java.util.Set.of("INST_CLERK"), "console:read", true));
        service.require(java.util.Set.of("PLATFORM_ADMIN"), "console:write", true);
    }

    @Test
    void unknownCodeFailsLoudly() {
        service.load();
        assertThrows(IllegalArgumentException.class, () -> service.state("PLATFORM_ADMIN", "no:such"));
    }

    @Test
    void unknownRoleDenied() {
        service.load();
        assertEquals(PermissionMatrix.TriState.DENY, service.state("HACKER", "handover:view"));
    }

    @Test
    void loadFailsWhenCapabilityHasNoHolder() {
        grantRows.removeIf(grant -> "console:write".equals(grant.capCode));
        assertThrows(IllegalStateException.class, service::load);
    }

    @Test
    void loadFailsWhenGrantReferencesUnknownCapability() {
        SysRoleCapability bad = new SysRoleCapability();
        bad.roleCode = "PLATFORM_ADMIN";
        bad.capCode = "no:such";
        bad.state = "Y";
        grantRows.add(bad);
        assertThrows(IllegalStateException.class, service::load);
    }

    @Test
    void loadFailsWhenPlatformAdminMissingY() {
        for (SysRoleCapability grant : grantRows) {
            if ("PLATFORM_ADMIN".equals(grant.roleCode) && "handover:view".equals(grant.capCode)) {
                grant.state = "C";
            }
        }
        assertThrows(IllegalStateException.class, service::load);
    }

    @Test
    void refreshReloadsWhenVersionChanges() {
        service.load();
        assertEquals("1", service.loadedVersion());
        when(configMapper.selectOne(any())).thenReturn(config("2"));
        service.refreshIfVersionChanged();
        assertEquals("2", service.loadedVersion());
    }

    @Test
    void updateRejectsBuiltinRole() {
        service.load();
        BizException ex = assertThrows(BizException.class,
                () -> service.updateRoleCapabilities("PLATFORM_ADMIN", Map.of(), "emp_admin"));
        assertEquals(403, ex.getCode());
    }

    @Test
    void updateRejectsUnknownCapability() {
        service.load();
        BizException ex = assertThrows(BizException.class,
                () -> service.updateRoleCapabilities("MAINT_TECH", Map.of("no:such", "Y"), "emp_admin"));
        assertEquals(422, ex.getCode());
    }

    @Test
    void updatePersistsAndBumpsVersion() {
        service.load();
        when(grantMapper.deleteByRole("MAINT_TECH")).thenReturn(1);
        when(grantMapper.insertGrant(eq("MAINT_TECH"), eq("handover:view"), eq("Y"))).thenReturn(1);
        when(configMapper.bumpPermissionVersion(eq("emp_admin"), any())).thenReturn(1);

        service.updateRoleCapabilities("MAINT_TECH", Map.of("handover:view", "Y"), "emp_admin");

        verify(grantMapper).deleteByRole("MAINT_TECH");
        verify(grantMapper).insertGrant("MAINT_TECH", "handover:view", "Y");
        verify(configMapper).bumpPermissionVersion(eq("emp_admin"), any());
        verify(configMapper, never()).updateById(any(SysConfig.class));
    }

    private static List<SysRoleDef> roleRows() {
        List<SysRoleDef> rows = new ArrayList<>();
        int sort = 0;
        for (String code : RoleCatalog.canonicalCodes()) {
            SysRoleDef role = new SysRoleDef();
            role.roleCode = code;
            role.name = code;
            role.department = RoleCatalog.departmentOf(code);
            role.principalType = RoleCatalog.principalTypeOf(code).name();
            role.adminConsole = RoleCatalog.canUseAdminConsole(code) ? 1 : 0;
            role.parentRole = null;
            role.builtin = "PLATFORM_ADMIN".equals(code) ? 1 : 0;
            role.status = 1;
            role.sort = sort++;
            rows.add(role);
        }
        return rows;
    }

    private static List<SysCapability> capRows() {
        List<SysCapability> rows = new ArrayList<>();
        int sort = 0;
        for (String code : List.of("handover:view", "console:read", "console:write")) {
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

    private static List<SysRoleCapability> grantRows() {
        List<SysRoleCapability> rows = new ArrayList<>();
        rows.add(grant("PLATFORM_ADMIN", "handover:view", "Y"));
        rows.add(grant("MAINT_TECH", "handover:view", "Y"));
        rows.add(grant("PLATFORM_ADMIN", "console:read", "Y"));
        rows.add(grant("INST_CLERK", "console:read", "C"));
        rows.add(grant("PLATFORM_ADMIN", "console:write", "Y"));
        return rows;
    }

    private static SysRoleCapability grant(String role, String cap, String state) {
        SysRoleCapability grant = new SysRoleCapability();
        grant.roleCode = role;
        grant.capCode = cap;
        grant.state = state;
        return grant;
    }

    private static SysConfig config(String value) {
        SysConfig config = new SysConfig();
        config.cfgKey = "permission.version";
        config.cfgValue = value;
        return config;
    }
}
