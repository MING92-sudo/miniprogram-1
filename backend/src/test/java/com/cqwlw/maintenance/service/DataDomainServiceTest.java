package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.BizExportApproval;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.mapper.BizExportApprovalMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.mapper.SysAuditLogMapper;
import com.cqwlw.maintenance.mapper.SysConfigMapper;
import com.cqwlw.maintenance.mapper.WorkOrderMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DataDomainServiceTest {

    private final SysConfigMapper configMapper = mock(SysConfigMapper.class);
    private final BizExportApprovalMapper approvalMapper = mock(BizExportApprovalMapper.class);
    private final SysAuditLogMapper auditMapper = mock(SysAuditLogMapper.class);
    private final ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
    private final WorkOrderMapper workOrderMapper = mock(WorkOrderMapper.class);
    private final MaintainRecordMapper recordMapper = mock(MaintainRecordMapper.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private final DataDomainService service = new DataDomainService(configMapper, approvalMapper, auditMapper,
            elevatorMapper, workOrderMapper, recordMapper, audit);

    @Test
    void configRangeValidation() {
        assertThrows(BizException.class, () -> service.setConfig("sla_minutes", "0", "admin"));
        assertThrows(BizException.class, () -> service.setConfig("sla_minutes", "241", "admin"));
        assertThrows(BizException.class, () -> service.setConfig("spotcheck_ratio", "101", "admin"));
    }

    /** 小程序统计页四格：managed/done/openFaults/pendingSigns 必须下发（openFaults 未注入 FaultMapper 时为 0） */
    @Test
    void statsExposesMiniprogramKpis() {
        when(elevatorMapper.selectCount(null)).thenReturn(12L);
        when(workOrderMapper.selectCount(null)).thenReturn(30L);
        when(workOrderMapper.selectCount(any())).thenReturn(20L);
        when(recordMapper.selectCount(any())).thenReturn(3L);

        java.util.Map<String, Object> stats = service.stats();

        assertEquals(12L, stats.get("managed"));
        assertEquals(20L, stats.get("done"));
        assertEquals(0L, stats.get("openFaults"));
        assertEquals(3L, stats.get("pendingSigns"));
    }

    @Test
    void statsMergesOverviewAggregates() {
        StatsOverviewService overview = mock(StatsOverviewService.class);
        when(overview.overview("emp_admin")).thenReturn(Map.of(
                "passRate", 90.0,
                "dualSignRate", 80.0,
                "pendingReview", 3L,
                "slaRate", 95.0,
                "expiringContracts", 2L,
                "statsWindowDays", 90));
        service.setStatsOverviewService(overview);

        Map<String, Object> stats = service.stats("emp_admin");

        assertEquals(90.0, stats.get("passRate"));
        assertEquals(80.0, stats.get("dualSignRate"));
        assertEquals(3L, stats.get("pendingReview"));
        assertEquals(95.0, stats.get("slaRate"));
        assertEquals(2L, stats.get("expiringContracts"));
        assertEquals(90, stats.get("statsWindowDays"));
    }

    @Test
    void statsScopesKpisByEmployeeScope() {
        EmployeeScopeService scope = mock(EmployeeScopeService.class);
        DirectoryService directory = mock(DirectoryService.class);
        FaultMapper faultMapper = mock(FaultMapper.class);
        service.setEmployeeScopeService(scope);
        service.setDirectoryService(directory);
        service.setFaultMapper(faultMapper);

        Employee emp = new Employee();
        emp.id = "e1";
        emp.role = "MAINT_SUP";
        when(scope.require("e1")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(Set.of("p1", "p2"));
        when(scope.visibleElevators(emp)).thenReturn(List.of(elev("el_1"), elev("el_2")));
        when(workOrderMapper.selectCount(any())).thenReturn(7L);
        when(recordMapper.selectCount(any())).thenReturn(4L);
        when(directory.scopedFaultQuery(emp)).thenReturn(new LambdaQueryWrapper<>());
        when(faultMapper.selectCount(any())).thenReturn(2L);

        Map<String, Object> stats = service.stats("e1");

        assertEquals(2L, stats.get("managed"));
        assertEquals(7L, stats.get("done"));
        assertEquals(2L, stats.get("openFaults"));
        assertEquals(4L, stats.get("pendingSigns"));
        verify(directory).scopedFaultQuery(emp);
    }

    private static Elevator elev(String id) {
        Elevator e = new Elevator();
        e.id = id;
        return e;
    }

    @Test
    void exportPurposeMinLength() {
        assertThrows(BizException.class, () -> service.requestExport("短", null, "u"));
        BizExportApproval a = service.requestExport("用于年度监管检查导出", "all", "u");
        assertEquals("PENDING", a.status);
    }

    @Test
    void approveOnlyPending() {
        BizExportApproval a = new BizExportApproval();
        a.id = "e1";
        a.status = "APPROVED";
        when(approvalMapper.selectById("e1")).thenReturn(a);
        assertThrows(BizException.class, () -> service.approveExport("e1", "admin"));
    }
}