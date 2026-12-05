package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.Fault;
import com.cqwlw.maintenance.entity.MaintainRecord;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StatsOverviewServiceTest {

    private EmployeeScopeService scope;
    private MaintainRecordMapper records;
    private FaultMapper faults;
    private MaintenanceContractMapper contracts;
    private DirectoryService directory;
    private StatsOverviewService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Fault.class);
        TableInfoHelper.initTableInfo(assistant, MaintainRecord.class);
        TableInfoHelper.initTableInfo(assistant, MaintenanceContract.class);
    }

    @BeforeEach
    void setUp() {
        scope = mock(EmployeeScopeService.class);
        records = mock(MaintainRecordMapper.class);
        faults = mock(FaultMapper.class);
        contracts = mock(MaintenanceContractMapper.class);
        directory = mock(DirectoryService.class);
        service = new StatsOverviewService(scope, records, faults, contracts, directory);
        when(directory.scopedFaultQuery(any())).thenReturn(new LambdaQueryWrapper<>());
    }

    @Test
    void recordsMetricsUseWindowAndScope() {
        Employee emp = employee("e1");
        when(scope.require("e1")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(Set.of("p1"));
        when(records.aggregateWindow(any(), eq(Set.of("p1"))))
                .thenReturn(Map.of("totalCount", 10L, "passCount", 9L, "dualCount", 8L));
        when(records.selectCount(any())).thenReturn(3L);

        Map<String, Object> out = service.overview("e1");

        assertEquals(90.0, out.get("passRate"));
        assertEquals(80.0, out.get("dualSignRate"));
        assertEquals(3L, out.get("pendingReview"));
        assertEquals(90, out.get("statsWindowDays"));
    }

    @Test
    void emptyScopeReturnsNullRatesWithoutRecordQuery() {
        Employee emp = employee("e1");
        when(scope.require("e1")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(Set.of());

        Map<String, Object> out = service.overview("e1");

        assertNull(out.get("passRate"));
        assertNull(out.get("dualSignRate"));
        assertEquals(0L, out.get("pendingReview"));
        verify(records, never()).aggregateWindow(any(), any());
        verify(records, never()).selectCount(any());
    }

    @Test
    void adminScopeQueriesAllRecords() {
        Employee emp = employee("boss");
        when(scope.require("boss")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(null);
        when(records.aggregateWindow(any(), isNull()))
                .thenReturn(Map.of("totalCount", 4L, "passCount", 4L, "dualCount", 2L));
        when(records.selectCount(any())).thenReturn(0L);

        Map<String, Object> out = service.overview("boss");

        verify(records).aggregateWindow(any(), isNull());
        assertEquals(100.0, out.get("passRate"));
    }

    @Test
    void zeroDenominatorReturnsNullRates() {
        Employee emp = employee("boss");
        when(scope.require("boss")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(null);
        when(records.aggregateWindow(any(), isNull()))
                .thenReturn(Map.of("totalCount", 0L, "passCount", 0L, "dualCount", 0L));
        when(records.selectCount(any())).thenReturn(0L);

        Map<String, Object> out = service.overview("boss");

        assertNull(out.get("passRate"));
        assertNull(out.get("dualSignRate"));
    }

    @Test
    void slaUsesOnTimeForClosedAndOpen() {
        Employee emp = employee("boss");
        when(scope.require("boss")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(null);
        when(scope.visibleElevators(emp)).thenReturn(null);
        when(directory.scopedFaultQuery(emp)).thenReturn(new LambdaQueryWrapper<>());
        LocalDateTime now = TimeUtil.now();
        LocalDateTime deadline = now.plusHours(1);
        when(faults.selectList(any())).thenReturn(List.of(
                fault("f_closed_ok", "CLOSED", deadline, deadline.minusMinutes(5)),
                fault("f_closed_late", "CLOSED", deadline, deadline.plusMinutes(5)),
                fault("f_closed_no_finish", "CLOSED", deadline, null),
                fault("f_open_ok", "OPEN", now.plusMinutes(10), null),
                fault("f_open_late", "OPEN", now.minusMinutes(10), null),
                fault("f_cancelled", "CANCELLED", deadline, null),
                fault("f_no_deadline", "OPEN", null, null)));
        when(contracts.selectCount(any())).thenReturn(2L);

        Map<String, Object> out = service.overview("boss");

        assertEquals(40.0, out.get("slaRate"));
        assertEquals(2L, out.get("expiringContracts"));
    }

    @Test
    void slaNullWhenNoEligibleFaults() {
        Employee emp = employee("boss");
        when(scope.require("boss")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(null);
        when(directory.scopedFaultQuery(emp)).thenReturn(new LambdaQueryWrapper<>());
        when(faults.selectList(any())).thenReturn(List.of(
                fault("f_cancelled", "CANCELLED", TimeUtil.now(), null)));

        assertNull(service.overview("boss").get("slaRate"));
    }

    @Test
    void contractQueryUsesActiveAndNinetyDayWindow() {
        Employee emp = employee("boss");
        when(scope.require("boss")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(null);
        when(scope.visibleElevators(emp)).thenReturn(null);
        when(directory.scopedFaultQuery(emp)).thenReturn(new LambdaQueryWrapper<>());
        when(faults.selectList(any())).thenReturn(List.of());
        when(contracts.selectCount(any())).thenReturn(0L);

        service.overview("boss");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<MaintenanceContract>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(contracts).selectCount(captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("status"), sql);
        assertTrue(sql.contains("end_date >"), sql);
        assertTrue(sql.contains("end_date <="), sql);
    }

    @Test
    void expiringContractsScopedToVisibleProjects() {
        Employee emp = employee("e1");
        when(scope.require("e1")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(Set.of("p1"));
        when(scope.visibleElevators(emp)).thenReturn(List.of(
                elevator("el_1", "pj_1"), elevator("el_2", "pj_1"), elevator("el_3", "pj_2")));
        when(records.aggregateWindow(any(), any()))
                .thenReturn(Map.of("totalCount", 1L, "passCount", 1L, "dualCount", 1L));
        when(records.selectCount(any())).thenReturn(0L);
        when(faults.selectList(any())).thenReturn(List.of());
        when(contracts.selectCount(any())).thenReturn(5L);

        Map<String, Object> out = service.overview("e1");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<MaintenanceContract>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(contracts).selectCount(captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("project_id"), sql);
        assertEquals(5L, out.get("expiringContracts"));
    }

    @Test
    void expiringContractsUnscopedForUnlimitedVisibility() {
        Employee emp = employee("boss");
        when(scope.require("boss")).thenReturn(emp);
        when(scope.visibleReadPlatformIds(emp)).thenReturn(null);
        when(scope.visibleElevators(emp)).thenReturn(null);
        when(records.aggregateWindow(any(), isNull()))
                .thenReturn(Map.of("totalCount", 1L, "passCount", 1L, "dualCount", 1L));
        when(records.selectCount(any())).thenReturn(0L);
        when(faults.selectList(any())).thenReturn(List.of());
        when(contracts.selectCount(any())).thenReturn(9L);

        service.overview("boss");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<MaintenanceContract>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(contracts).selectCount(captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertFalse(sql.contains("project_id"), sql);
    }

    private static Elevator elevator(String id, String projectId) {
        Elevator e = new Elevator();
        e.id = id;
        e.projectId = projectId;
        return e;
    }

    private static Fault fault(String id, String status, LocalDateTime deadline, LocalDateTime finishedAt) {
        Fault f = new Fault();
        f.id = id;
        f.status = status;
        f.deadline = deadline;
        f.finishedAt = finishedAt;
        return f;
    }

    private static Employee employee(String id) {
        Employee e = new Employee();
        e.id = id;
        e.role = "MAINT_MGR";
        return e;
    }
}
