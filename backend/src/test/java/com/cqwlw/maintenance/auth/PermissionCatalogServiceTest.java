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
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PermissionCatalogServiceTest {

    private static final StaticPermissionService STATICS = new StaticPermissionService();

    private List<SysRoleDef> roleRows;
    private List<SysCapability> capRows;
    private List<SysRoleCapability> grantRows;
    private SysRoleDefMapper roleMapper;
    private SysCapabilityMapper capabilityMapper;
    private SysRoleCapabilityMapper grantMapper;
    private SysConfigMapper configMapper;
    private PermissionCatalogService service;

    @BeforeEach
    void setUp() {
        roleRows = roleRows();
        capRows = capRows();
        grantRows = grantRows();
        roleMapper = mock(SysRoleDefMapper.class);
        capabilityMapper = mock(SysCapabilityMapper.class);
        grantMapper = mock(SysRoleCapabilityMapper.class);
        configMapper = mock(SysConfigMapper.class);
        when(roleMapper.selectList(isNull())).thenReturn(roleRows);
        when(capabilityMapper.selectList(isNull())).thenReturn(capRows);
        when(grantMapper.selectList(isNull())).thenReturn(grantRows);
        when(configMapper.selectOne(any())).thenReturn(config("1"));
        service = new PermissionCatalogService(roleMapper, capabilityMapper, grantMapper, configMapper, "db", false);
    }

    @Test
    void snapshotParityWithStaticMatrix() {
        service.load();
        for (String role : RoleCatalog.canonicalCodes()) {
            for (String code : allCodes()) {
                assertEquals(STATICS.state(role, code), service.state(role, code), role + "/" + code);
            }
        }
    }

    @Test
    void requireSemantics() {
        service.load();
        service.require(Set.of("LEADER"), "contract:view", false);
        assertThrows(BizException.class, () -> service.require(Set.of("LEADER"), "contract:view", true));
        service.require(Set.of("PLATFORM_ADMIN"), "handover:create", true);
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
        grantRows.removeIf(g -> "client:evaluate".equals(g.capCode));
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
    void loadFailsWhenDbDiffersFromStatic() {
        for (SysRoleCapability grant : grantRows) {
            if ("LEADER".equals(grant.roleCode) && "handover:view".equals(grant.capCode)) {
                grant.state = "C";
            }
        }
        assertThrows(IllegalStateException.class, strictService()::load);
    }

    @Test
    void loadFailsWhenRoleMissingFromDb() {
        roleRows.removeIf(role -> "INSTALLER".equals(role.roleCode));
        grantRows.removeIf(grant -> "INSTALLER".equals(grant.roleCode));
        assertThrows(IllegalStateException.class, strictService()::load);
    }

    @Test
    void loadFailsWhenCapabilityMissingFromDb() {
        capRows.removeIf(capability -> "client:download".equals(capability.code));
        grantRows.removeIf(grant -> "client:download".equals(grant.capCode));
        assertThrows(IllegalStateException.class, strictService()::load);
    }

    private PermissionCatalogService strictService() {
        SysRoleDefMapper roleMapper = mock(SysRoleDefMapper.class);
        SysCapabilityMapper capabilityMapper = mock(SysCapabilityMapper.class);
        SysRoleCapabilityMapper grantMapper = mock(SysRoleCapabilityMapper.class);
        when(roleMapper.selectList(isNull())).thenReturn(roleRows);
        when(capabilityMapper.selectList(isNull())).thenReturn(capRows);
        when(grantMapper.selectList(isNull())).thenReturn(grantRows);
        return new PermissionCatalogService(roleMapper, capabilityMapper, grantMapper, configMapper, "db", true);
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
        when(configMapper.updateById(any(SysConfig.class))).thenReturn(1);

        service.updateRoleCapabilities("MAINT_TECH", Map.of("handover:view", "Y"), "emp_admin");

        verify(grantMapper).deleteByRole("MAINT_TECH");
        verify(grantMapper).insertGrant("MAINT_TECH", "handover:view", "Y");
        ArgumentCaptor<SysConfig> captor = ArgumentCaptor.forClass(SysConfig.class);
        verify(configMapper).updateById(captor.capture());
        assertEquals("2", captor.getValue().cfgValue);
    }

    private static SysConfig config(String value) {
        SysConfig config = new SysConfig();
        config.cfgKey = "permission.version";
        config.cfgValue = value;
        return config;
    }

    private static List<String> allCodes() {
        List<String> codes = new ArrayList<>(PermissionMatrix.canonicalCapabilities());
        codes.add(PermissionMatrix.CONSOLE_READ);
        codes.add(PermissionMatrix.CONSOLE_WRITE);
        return codes;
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
        for (String code : allCodes()) {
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
        for (String role : RoleCatalog.canonicalCodes()) {
            for (String code : allCodes()) {
                PermissionMatrix.TriState state = STATICS.state(role, code);
                if (state != PermissionMatrix.TriState.DENY) {
                    SysRoleCapability grant = new SysRoleCapability();
                    grant.roleCode = role;
                    grant.capCode = code;
                    grant.state = state.name();
                    rows.add(grant);
                }
            }
        }
        return rows;
    }
}
