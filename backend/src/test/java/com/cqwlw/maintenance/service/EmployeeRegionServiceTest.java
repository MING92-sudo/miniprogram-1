package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.EmployeeRegion;
import com.cqwlw.maintenance.mapper.EmployeeRegionMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EmployeeRegionServiceTest {

    @Test
    void hydrateTreatsNoRowsAsUnlimited() {
        EmployeeRegionMapper mapper = mock(EmployeeRegionMapper.class);
        when(mapper.selectRegionIds("e1")).thenReturn(List.of());
        Employee e = new Employee();
        e.id = "e1";

        new EmployeeRegionService(mapper).hydrate(e);

        assertEquals(List.of(), e.regionIds);
    }

    @Test
    void hydrateAllFillsEmptyForEmployeesWithoutRows() {
        EmployeeRegionMapper mapper = mock(EmployeeRegionMapper.class);
        when(mapper.selectByEmployeeIds(List.of("e1", "e2")))
                .thenReturn(List.of(row("e1", "r1")));
        Employee a = new Employee();
        a.id = "e1";
        Employee b = new Employee();
        b.id = "e2";

        new EmployeeRegionService(mapper).hydrateAll(List.of(a, b));

        assertEquals(List.of("r1"), a.regionIds);
        assertEquals(List.of(), b.regionIds);
    }

    @Test
    void replaceDeletesThenInsertsDeduped() {
        EmployeeRegionMapper mapper = mock(EmployeeRegionMapper.class);

        new EmployeeRegionService(mapper).replace("e1", List.of("r1", "r1", " ", "r2"));

        verify(mapper).deleteByEmployee("e1");
        verify(mapper).insertIgnore("e1", "r1");
        verify(mapper).insertIgnore("e1", "r2");
        verify(mapper, never()).insertIgnore("e1", " ");
    }

    @Test
    void addAllSkipsBlankAndDuplicates() {
        EmployeeRegionMapper mapper = mock(EmployeeRegionMapper.class);

        new EmployeeRegionService(mapper).addAll("e1", List.of("r1", "r1", " "));

        verify(mapper).insertIgnore("e1", "r1");
        verify(mapper, never()).insertIgnore("e1", " ");
    }

    @Test
    void employeeIdsInRegionsQueriesMapper() {
        EmployeeRegionMapper mapper = mock(EmployeeRegionMapper.class);
        when(mapper.selectEmployeeIdsByRegions(List.of("r1", "r2"))).thenReturn(List.of("e1"));

        assertEquals(List.of("e1"),
                new EmployeeRegionService(mapper).employeeIdsInRegions(List.of("r1", "r2")));
    }

    @Test
    void emptyInputsDoNotQueryDatabase() {
        EmployeeRegionMapper mapper = mock(EmployeeRegionMapper.class);
        EmployeeRegionService service = new EmployeeRegionService(mapper);

        assertEquals(Map.of(), service.byEmployeeIds(List.of()));
        assertEquals(List.of(), service.employeeIdsInRegions(List.of()));

        verifyNoInteractions(mapper);
    }

    private static EmployeeRegion row(String employeeId, String regionId) {
        EmployeeRegion row = new EmployeeRegion();
        row.employeeId = employeeId;
        row.regionId = regionId;
        return row;
    }
}
