package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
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

    @BeforeEach
    void setUp() {
        scope = mock(EmployeeScopeService.class);
        records = mock(MaintainRecordMapper.class);
        faults = mock(FaultMapper.class);
        contracts = mock(MaintenanceContractMapper.class);
        directory = mock(DirectoryService.class);
        service = new StatsOverviewService(scope, records, faults, contracts, directory);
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

    private static Employee employee(String id) {
        Employee e = new Employee();
        e.id = id;
        e.role = "MAINT_MGR";
        return e;
    }
}
