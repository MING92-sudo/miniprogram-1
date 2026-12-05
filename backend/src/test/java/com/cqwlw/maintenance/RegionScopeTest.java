package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.service.EmployeeRegionService;
import com.cqwlw.maintenance.service.EmployeeScopeService;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegionScopeTest {

    private static Employee emp(String id, String role, String regionId, String groupName, String platformId) {
        Employee e = new Employee();
        e.id = id;
        e.name = id;
        e.role = role;
        e.regionId = regionId;
        e.groupName = groupName;
        e.platformId = platformId;
        return e;
    }

    private static EmployeeScopeService service(List<Employee> regionMembers, List<Employee> groupMembers) {
        EmployeeMapper mapper = mock(EmployeeMapper.class);
        // 第 1 次 selectList = 区域成员；第 2 次（组长）= 班组成员
        when(mapper.selectList(any())).thenReturn(regionMembers, groupMembers);
        return new EmployeeScopeService(mapper);
    }

    /** 维保人员：只看到本区域电梯（同区同事名下的也算），看不到外区域 */
    @Test
    void workerSeesOnlyOwnRegionElevators() {
        Employee me = emp("emp_a", "MAINT_TECH", "r1", "g1", "wp_a");
        Employee peer = emp("emp_b", "MAINT_TECH", "r1", "g2", "wp_b");
        EmployeeScopeService svc = service(List.of(me, peer), List.of());

        Set<String> ids = svc.visibleReadPlatformIds(me);
        assertEquals(Set.of("wp_a", "wp_b"), ids);
        assertFalse(ids.contains("wp_outside"));
    }

    /** 组长：区域 ∪ 本班组（跨区组员也能看到） */
    @Test
    void leaderSeesRegionPlusGroup() {
        Employee leader = emp("emp_l", "LEADER", "r1", "g1", "wp_l");
        Employee regionPeer = emp("emp_r", "MAINT_TECH", "r1", "g9", "wp_r");
        Employee groupPeer = emp("emp_g", "MAINT_TECH", "r2", "g1", "wp_g");
        EmployeeScopeService svc = service(List.of(leader, regionPeer), List.of(leader, groupPeer));

        assertEquals(Set.of("wp_l", "wp_r", "wp_g"), svc.visibleReadPlatformIds(leader));
    }

    /** 多区域：同事读范围取所有关联区域的并集 */
    @Test
    void multiRegionWorkerSeesPeersAcrossAllRegions() {
        Employee me = emp("emp_a", "MAINT_TECH", null, "g1", "wp_a");
        me.regionIds = List.of("r1", "r2");
        Employee peer1 = emp("emp_b", "MAINT_TECH", "r1", "g2", "wp_b");
        Employee peer2 = emp("emp_c", "MAINT_TECH", "r2", "g3", "wp_c");
        EmployeeMapper mapper = mock(EmployeeMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(peer1, peer2));
        EmployeeRegionService regions = mock(EmployeeRegionService.class);
        when(regions.employeeIdsInRegions(List.of("r1", "r2"))).thenReturn(List.of("emp_b", "emp_c"));
        EmployeeScopeService svc = new EmployeeScopeService(mapper);
        svc.setEmployeeRegionService(regions);

        assertEquals(Set.of("wp_a", "wp_b", "wp_c"), svc.visibleReadPlatformIds(me));
    }

    /** 多区域只扩大读范围，不扩大代签到/签退写范围 */
    @Test
    void multiRegionWriteScopeStaysSelfOnly() {
        Employee me = emp("emp_a", "MAINT_TECH", null, "g1", "wp_a");
        me.regionIds = List.of("r1", "r2");
        Employee peer = emp("emp_b", "MAINT_TECH", "r1", "g2", "wp_b");
        EmployeeMapper mapper = mock(EmployeeMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(peer));
        EmployeeRegionService regions = mock(EmployeeRegionService.class);
        when(regions.employeeIdsInRegions(List.of("r1", "r2"))).thenReturn(List.of("emp_b"));
        EmployeeScopeService svc = new EmployeeScopeService(mapper);
        svc.setEmployeeRegionService(regions);

        assertEquals(Set.of("wp_a"), svc.visibleWorkerPlatformIds(me));
        assertTrue(svc.visibleReadPlatformIds(me).contains("wp_b"));
    }

    /** 空集合=不限区域：不展开同事，仍只看本人/班组 */
    @Test
    void emptyRegionIdsDoNotExpandColleagues() {
        Employee me = emp("emp_a", "MAINT_TECH", null, "g1", "wp_a");
        me.regionIds = List.of();
        EmployeeRegionService regions = mock(EmployeeRegionService.class);
        EmployeeScopeService svc = new EmployeeScopeService(mock(EmployeeMapper.class));
        svc.setEmployeeRegionService(regions);

        assertEquals(Set.of("wp_a"), svc.visibleReadPlatformIds(me));
        verify(regions, never()).employeeIdsInRegions(any());
    }

    /** require 负责把区域集合挂到员工上，供后续谓词使用 */
    @Test
    void requireHydratesRegions() {
        Employee me = emp("emp_a", "MAINT_TECH", "r1", "g1", "wp_a");
        EmployeeMapper mapper = mock(EmployeeMapper.class);
        when(mapper.selectById("emp_a")).thenReturn(me);
        EmployeeRegionService regions = mock(EmployeeRegionService.class);
        EmployeeScopeService svc = new EmployeeScopeService(mapper);
        svc.setEmployeeRegionService(regions);

        assertSame(me, svc.require("emp_a"));
        verify(regions).hydrate(me);
    }

    /** 未分区（region_id 为空 = 存量数据）：一律按原口径，只看本人 */
    @Test
    void unassignedRegionFallsBackToSelf() {
        Employee me = emp("emp_a", "MAINT_TECH", null, "g1", "wp_a");
        EmployeeScopeService svc = service(List.of(), List.of());
        assertEquals(Set.of("wp_a"), svc.visibleReadPlatformIds(me));
    }

    /** 安装部/商务不接触工单电梯域：空集合（不是 null，null 表示不限） */
    @Test
    void nonFieldRolesSeeNothing() {
        Employee biz = emp("emp_b", "MAINT_BIZ", "r1", null, "wp_b");
        Employee install = emp("emp_i", "INST_CLERK", "r1", null, "wp_i");
        EmployeeScopeService svc = service(List.of(), List.of());
        assertEquals(Set.of(), svc.visibleReadPlatformIds(biz));
        assertEquals(Set.of(), svc.visibleReadPlatformIds(install));
    }

    /** 管理角色不限（null），维保经理/质量负责人看整个维保部 */
    @Test
    void managersAreUnrestricted() {
        EmployeeScopeService svc = service(List.of(), List.of());
        assertNull(svc.visibleReadPlatformIds(emp("a", "PLATFORM_ADMIN", null, null, "wp_a")));
        assertNull(svc.visibleReadPlatformIds(emp("m", "MAINT_MGR", "r1", null, "wp_m")));
        assertNull(svc.visibleReadPlatformIds(emp("q", "MAINT_QUALITY", "r1", null, "wp_q")));
    }

    @Test
    void writeScopeStaysStrictEvenInSameRegion() {
        Employee me = emp("emp_a", "MAINT_TECH", "r1", "g1", "wp_a");
        Employee peer = emp("emp_b", "MAINT_TECH", "r1", "g1", "wp_b");
        EmployeeMapper mapper = mock(EmployeeMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(me, peer));
        EmployeeScopeService svc = new EmployeeScopeService(mapper);

        assertEquals(Set.of("wp_a"), svc.visibleWorkerPlatformIds(me));
        assertTrue(svc.visibleReadPlatformIds(me).contains("wp_b"));
    }

    /** LEADER 独立为只读班组角色，不再获得 MAINT_SUP 写范围。 */
    @Test
    void leaderHasTeamReadButNoWriteScope() {
        Employee leader = emp("emp_l", "LEADER", null, "g1", "wp_l");
        Employee member = emp("emp_m", "MAINT_TECH", null, "g1", "wp_m");
        EmployeeMapper mapper = mock(EmployeeMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(leader, member));
        EmployeeScopeService svc = new EmployeeScopeService(mapper);
        assertEquals(Set.of("wp_l", "wp_m"), svc.visibleReadPlatformIds(leader));
        assertEquals(Set.of(), svc.visibleWorkerPlatformIds(leader));
    }

    /** require() 对无效 empId 仍抛 401（回归） */
    @Test
    void requireRejectsUnknownEmployee() {
        EmployeeMapper mapper = mock(EmployeeMapper.class);
        when(mapper.selectById("nobody")).thenReturn(null);
        EmployeeScopeService svc = new EmployeeScopeService(mapper);
        BizException ex = assertThrows(BizException.class, () -> svc.require("nobody"));
        assertEquals(401, ex.getCode());
    }

    @Test
    void canonicalMaintMgrGetsDeptWideRead() {
        Employee mgr = emp("emp_m", "MAINT_MGR", null, null, "wp_m");
        EmployeeScopeService svc = service(List.of(), List.of());
        assertNull(svc.visibleReadPlatformIds(mgr));
    }

    /** MAINT_SUP 保持本班组读+写谓词，不再本人兜底。 */
    @Test
    void canonicalMaintSupGetsTeamScope() {
        Employee sup = emp("emp_s", "MAINT_SUP", null, "g1", "wp_s");
        Employee mate = emp("emp_t", "MAINT_TECH", null, "g1", "wp_t");
        EmployeeScopeService svc = service(List.of(sup, mate), List.of(sup, mate));
        assertEquals(Set.of("wp_s", "wp_t"), svc.visibleReadPlatformIds(sup));
        assertEquals(Set.of("wp_s", "wp_t"), svc.visibleWorkerPlatformIds(sup));
    }

    @Test
    void canonicalPlatformAdminUnrestricted() {
        Employee pa = emp("emp_p", "PLATFORM_ADMIN", null, null, null);
        EmployeeScopeService svc = service(List.of(), List.of());
        assertNull(svc.visibleReadPlatformIds(pa));
        assertNull(svc.visibleWorkerPlatformIds(pa));
        assertNull(svc.visibleCreatorIds(pa));
    }

    @Test
    void canonicalInstallRolesNoFieldAccess() {
        EmployeeScopeService svc = service(List.of(), List.of());
        assertTrue(svc.visibleReadPlatformIds(emp("emp_pm", "INST_PM", null, null, "wp_pm")).isEmpty());
        assertTrue(svc.visibleReadPlatformIds(emp("emp_iw", "INSTALLER", null, null, "wp_iw")).isEmpty());
        assertTrue(svc.visibleReadPlatformIds(emp("emp_im", "INST_MGR", null, null, "wp_im")).isEmpty());
    }
}
