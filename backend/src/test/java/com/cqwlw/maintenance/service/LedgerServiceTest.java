package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.BizElevatorChange;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.entity.Region;
import com.cqwlw.maintenance.entity.SysInvite;
import com.cqwlw.maintenance.entity.SysOrg;
import com.cqwlw.maintenance.mapper.BizElevatorChangeMapper;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.mapper.RegionMapper;
import com.cqwlw.maintenance.mapper.SysInviteMapper;
import com.cqwlw.maintenance.mapper.SysOrgMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LedgerServiceTest {

    private final SysOrgMapper orgMapper = mock(SysOrgMapper.class);
    private final BizProjectMapper projectMapper = mock(BizProjectMapper.class);
    private final SysInviteMapper inviteMapper = mock(SysInviteMapper.class);
    private final BizElevatorChangeMapper changeMapper = mock(BizElevatorChangeMapper.class);
    private final ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
    private final EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
    private final RegionMapper regionMapper = mock(RegionMapper.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final LedgerService service = new LedgerService(orgMapper, projectMapper, inviteMapper, changeMapper,
            elevatorMapper, employeeMapper, regionMapper, audit);

    @Test
    void unitOrgCannotHaveChildren() {
        SysOrg unit = new SysOrg();
        unit.id = "u1";
        unit.type = "UNIT";
        when(orgMapper.selectById("u1")).thenReturn(unit);
        BizException e = assertThrows(BizException.class, () ->
                service.createOrg(Map.of("type", "TEAM", "name", "x", "parentId", "u1"), "admin"));
        assertEquals(422, e.getCode());
    }

    @Test
    void createOrgUnderDeptOk() {
        SysOrg dept = new SysOrg();
        dept.id = "d1";
        dept.type = "DEPT";
        when(orgMapper.selectById("d1")).thenReturn(dept);
        SysOrg org = service.createOrg(Map.of("type", "TEAM", "name", "班组", "parentId", "d1"), "admin");
        assertEquals("TEAM", org.type);
        verify(orgMapper).insert(any(SysOrg.class));
    }

    @Test
    void memberRowExposesAllRegions() {
        Employee e = new Employee();
        e.id = "emp_multi";
        e.name = "张伟";
        e.phone = "13800000001";
        e.role = "MAINT_TECH";
        e.department = "MAINT";
        e.regionIds = List.of("r1", "r2");
        when(employeeMapper.selectList(any())).thenReturn(List.of(e));
        Region r1 = new Region();
        r1.id = "r1";
        r1.name = "渝北区";
        Region r2 = new Region();
        r2.id = "r2";
        r2.name = "江北区";
        when(regionMapper.selectById("r1")).thenReturn(r1);
        when(regionMapper.selectById("r2")).thenReturn(r2);
        SysOrg company = new SysOrg();
        company.id = "c1";
        company.type = "COMPANY";
        company.name = "维保公司";
        when(orgMapper.selectById("c1")).thenReturn(company);

        List<Map<String, Object>> rows = service.orgMembers("c1");

        assertEquals(1, rows.size());
        assertEquals(List.of("r1", "r2"), rows.get(0).get("regionIds"));
        assertEquals(List.of("渝北区", "江北区"), rows.get(0).get("regionNames"));
        assertEquals("渝北区、江北区", rows.get(0).get("regionText"));
    }

    @Test
    void createProjectGeneratesProjectNo() {
        when(projectMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.<BizProject>of());
        service.createProject(Map.of("name", "新项目"), "admin");
        ArgumentCaptor<BizProject> captor = ArgumentCaptor.forClass(BizProject.class);
        verify(projectMapper).insert(captor.capture());
        String prefix = "XM-" + LocalDate.now(TimeUtil.ZONE).getYear() + "-";
        assertTrue(captor.getValue().projectNo.matches(prefix + "\\d{4}"));
    }

    @Test
    void createProjectGeneratesNextSequence() {
        BizProject existing = new BizProject();
        existing.projectNo = "XM-" + LocalDate.now(TimeUtil.ZONE).getYear() + "-0007";
        when(projectMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(existing));
        service.createProject(Map.of("name", "新项目"), "admin");
        ArgumentCaptor<BizProject> captor = ArgumentCaptor.forClass(BizProject.class);
        verify(projectMapper).insert(captor.capture());
        assertTrue(captor.getValue().projectNo.endsWith("-0008"));
    }

    @Test
    void createProjectKeepsExplicitProjectNo() {
        service.createProject(Map.of("projectNo", "custom-1", "name", "新项目"), "admin");
        ArgumentCaptor<BizProject> captor = ArgumentCaptor.forClass(BizProject.class);
        verify(projectMapper).insert(captor.capture());
        assertEquals("custom-1", captor.getValue().projectNo);
    }

    @Test
    void deptMustHangUnderCompany() {
        BizException noParent = assertThrows(BizException.class,
                () -> service.createOrg(Map.of("type", "DEPT", "name", "维保部"), "admin"));
        assertEquals(422, noParent.getCode());

        SysOrg dept = new SysOrg();
        dept.id = "d1";
        dept.type = "DEPT";
        when(orgMapper.selectById("d1")).thenReturn(dept);
        BizException nested = assertThrows(BizException.class,
                () -> service.createOrg(Map.of("type", "DEPT", "name", "维保部", "parentId", "d1"), "admin"));
        assertEquals(422, nested.getCode());
        assertTrue(nested.getMessage().contains("公司"));
    }

    @Test
    void teamMustHangUnderDept() {
        SysOrg company = new SysOrg();
        company.id = "c1";
        company.type = "COMPANY";
        when(orgMapper.selectById("c1")).thenReturn(company);
        BizException e = assertThrows(BizException.class,
                () -> service.createOrg(Map.of("type", "TEAM", "name", "维保一班", "parentId", "c1"), "admin"));
        assertEquals(422, e.getCode());
    }

    @Test
    void companyMustBeSingleRoot() {
        when(orgMapper.selectCount(any())).thenReturn(1L);
        BizException dup = assertThrows(BizException.class,
                () -> service.createOrg(Map.of("type", "COMPANY", "name", "第二家公司"), "admin"));
        assertEquals(422, dup.getCode());

        when(orgMapper.selectCount(any())).thenReturn(0L);
        SysOrg ok = service.createOrg(Map.of("type", "COMPANY", "name", "重庆博威电梯有限公司"), "admin");
        assertEquals("COMPANY", ok.type);
    }

    @Test
    void companyCannotHaveParent() {
        SysOrg company = new SysOrg();
        company.id = "c1";
        company.type = "COMPANY";
        when(orgMapper.selectById("c1")).thenReturn(company);
        BizException e = assertThrows(BizException.class,
                () -> service.createOrg(Map.of("type", "COMPANY", "name", "某公司", "parentId", "c1"), "admin"));
        assertEquals(422, e.getCode());
    }

    @Test
    void projectOrgMustBeDept() {
        SysOrg company = new SysOrg();
        company.id = "c1";
        company.type = "COMPANY";
        when(orgMapper.selectById("c1")).thenReturn(company);
        BizException e = assertThrows(BizException.class, () -> service.createProject(
                Map.of("projectNo", "P1", "name", "项目", "maintOrgId", "c1"), "admin"));
        assertEquals(422, e.getCode());
    }

    @Test
    void confirmChangeRejectsSamePerson() {
        BizElevatorChange c = new BizElevatorChange();
        c.id = "c1";
        c.initiatorId = "e1";
        c.status = "PENDING";
        c.changeType = "DISABLE";
        when(changeMapper.selectById("c1")).thenReturn(c);
        BizException e = assertThrows(BizException.class, () -> service.confirmChange("c1", "e1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void confirmChangeAppliesElevatorStatus() {
        BizElevatorChange c = new BizElevatorChange();
        c.id = "c1";
        c.elevatorId = "el1";
        c.initiatorId = "e1";
        c.status = "PENDING";
        c.changeType = "SCRAP";
        when(changeMapper.selectById("c1")).thenReturn(c);
        Elevator el = new Elevator();
        el.id = "el1";
        el.status = "ACTIVE";
        when(elevatorMapper.selectById("el1")).thenReturn(el);
        BizElevatorChange done = service.confirmChange("c1", "e2");
        assertEquals("CONFIRMED", done.status);
        assertEquals("SCRAPPED", el.status);
        verify(elevatorMapper).updateById(el);
    }

    @Test
    void initiatorCannotConfirmWithSpoofedConfirmerId() {
        BizElevatorChange c = new BizElevatorChange();
        c.id = "c1";
        c.initiatorId = "e1";
        c.status = "PENDING";
        c.changeType = "DISABLE";
        when(changeMapper.selectById("c1")).thenReturn(c);
        BizException e = assertThrows(BizException.class, () -> service.confirmChange("c1", "e1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void confirmerComesFromAuthenticatedActor() {
        BizElevatorChange c = new BizElevatorChange();
        c.id = "c1";
        c.elevatorId = "el1";
        c.initiatorId = "e1";
        c.status = "PENDING";
        c.changeType = "DISABLE";
        when(changeMapper.selectById("c1")).thenReturn(c);
        BizElevatorChange done = service.confirmChange("c1", "e3");
        assertEquals("e3", done.confirmerId);
    }

    @Test
    void inviteValidityRange() {
        assertThrows(BizException.class, () -> service.createInvite(Map.of("validDays", 0), "admin"));
        assertThrows(BizException.class, () -> service.createInvite(Map.of("validDays", 31), "admin"));
        SysInvite inv = service.createInvite(Map.of("validDays", 7), "admin");
        assertEquals("ACTIVE", inv.status);
        assertEquals(7, inv.validDays);
    }

    @Test
    void withdrawOnlyActive() {
        SysInvite inv = new SysInvite();
        inv.id = "i1";
        inv.status = "WITHDRAWN";
        when(inviteMapper.selectById("i1")).thenReturn(inv);
        assertThrows(BizException.class, () -> service.withdrawInvite("i1", "admin"));
    }

    @Test
    void projectsUseLatestContractLinkedToProject() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        service.setContractMapper(contractMapper);
        BizProject p = new BizProject();
        p.id = "pj_1";
        p.contractId = "ct_old";
        p.contractEndDate = "2027-01-01";
        when(projectMapper.selectList(any())).thenReturn(List.of(p));
        MaintenanceContract old = new MaintenanceContract();
        old.id = "ct_old";
        old.projectId = "pj_1";
        old.endDate = LocalDate.of(2027, 1, 1);
        MaintenanceContract latest = new MaintenanceContract();
        latest.id = "ct_new";
        latest.projectId = "pj_1";
        latest.endDate = LocalDate.of(2028, 1, 1);
        when(contractMapper.selectList(any())).thenReturn(List.of(old, latest));

        assertEquals("ct_new", service.projects().get(0).contractId);
        assertEquals("2028-01-01", p.contractEndDate);
    }

    @Test
    void updateProjectPersistsProjectNoAndName() {
        BizProject p = new BizProject();
        p.id = "pj_1";
        p.projectNo = "OLD";
        p.name = "旧项目";
        when(projectMapper.selectById("pj_1")).thenReturn(p);

        service.updateProject("pj_1", Map.of("projectNo", "NEW", "name", "新项目", "elevatorCount", 3), "admin");

        assertEquals("NEW", p.projectNo);
        assertEquals("新项目", p.name);
        assertEquals(3, p.elevatorCount);
        verify(projectMapper).updateById(p);
    }

    @Test
    void updateProjectRejectsBlankProjectNo() {
        BizProject p = new BizProject();
        p.id = "pj_1";
        when(projectMapper.selectById("pj_1")).thenReturn(p);
        BizException e = assertThrows(BizException.class,
                () -> service.updateProject("pj_1", Map.of("projectNo", " "), "admin"));
        assertEquals(422, e.getCode());
    }

    @Test
    void updateOrgPersistsCode() {
        SysOrg org = new SysOrg();
        org.id = "o1";
        org.type = "TEAM";
        org.code = "OLD";
        when(orgMapper.selectById("o1")).thenReturn(org);

        service.updateOrg("o1", Map.of("code", "NEW"), "admin");

        assertEquals("NEW", org.code);
        verify(orgMapper).updateById(org);
    }

    @Test
    void updateOrgRejectsTypeChangeWithChildren() {
        SysOrg org = new SysOrg();
        org.id = "o1";
        org.type = "DEPT";
        org.parentId = "c1";
        when(orgMapper.selectById("o1")).thenReturn(org);
        when(orgMapper.selectCount(any())).thenReturn(1L);

        BizException e = assertThrows(BizException.class,
                () -> service.updateOrg("o1", Map.of("type", "TEAM"), "admin"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("下级"));
    }
}