package com.cqwlw.maintenance;

import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.service.BillingScopeService;
import com.cqwlw.maintenance.service.EmployeeScopeService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BillingScopeServiceTest {

    @BeforeAll
    static void initTableInfo() {
        var assistant = new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Elevator.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, MaintenanceContract.class);
    }

    @Test
    void conditionalReaderSeesOnlyContractsOfVisibleElevators() {
        EmployeeScopeService scopeService = mock(EmployeeScopeService.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        Employee reader = new Employee();
        reader.id = "emp_sup";
        reader.role = "MAINT_SUP";
        Elevator elevator = new Elevator();
        elevator.id = "el_1";
        elevator.workerPlatformId = "P1";
        elevator.projectId = "pj_1";
        MaintenanceContract contract = new MaintenanceContract();
        contract.id = "ct_1";
        contract.projectId = "pj_1";
        when(scopeService.require("emp_sup")).thenReturn(reader);
        when(scopeService.visibleReadPlatformIds(reader)).thenReturn(Set.of("P1"));
        when(elevatorMapper.selectList(any())).thenReturn(List.of(elevator));
        when(projectMapper.selectList(null)).thenReturn(List.of());
        when(contractMapper.selectList(any())).thenReturn(List.of(contract));
        BillingScopeService svc = new BillingScopeService(scopeService, elevatorMapper, contractMapper, projectMapper);
        svc.setPermissionService(com.cqwlw.maintenance.auth.SeedPermissionService.create());

        Set<String> visible = svc.visibleContractIds("emp_sup", Set.of("MAINT_SUP"));

        assertEquals(Set.of("ct_1"), visible);
    }

    @Test
    void managerHasUnlimitedScope() {
        BillingScopeService svc = new BillingScopeService(mock(EmployeeScopeService.class),
                mock(ElevatorMapper.class), mock(MaintenanceContractMapper.class), mock(BizProjectMapper.class));
        svc.setPermissionService(com.cqwlw.maintenance.auth.SeedPermissionService.create());

        assertNull(svc.visibleContractIds("emp_mgr", Set.of("MAINT_MGR")));
        assertNull(svc.visibleContractIds("emp_biz", Set.of("MAINT_BIZ")));
    }
}
