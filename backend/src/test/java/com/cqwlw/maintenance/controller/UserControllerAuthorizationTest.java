package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.Region;
import com.cqwlw.maintenance.entity.SysUserRole;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.RegionMapper;
import com.cqwlw.maintenance.mapper.SysUserRoleMapper;
import com.cqwlw.maintenance.service.EmployeeRegionService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserControllerAuthorizationTest {

    private final EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
    private final SysUserRoleMapper userRoleMapper = mock(SysUserRoleMapper.class);
    private final UserController controller = new UserController(employeeMapper, userRoleMapper);

    @Test
    void departmentManagerCannotCreatePlatformAdmin() {
        BizException ex = assertThrows(BizException.class, () -> controller.create(
                Map.of("name", "越权账号", "phone", "13800000031", "roles", List.of("PLATFORM_ADMIN")),
                request("emp_mgr", "MAINT_MGR")));

        assertEquals(1403, ex.getCode());
        verify(employeeMapper, never()).insert(any(Employee.class));
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
    }

    @Test
    void supervisorCannotCreateHigherOrCrossDepartmentRole() {
        for (String role : List.of("MAINT_MGR", "INST_PM")) {
            BizException ex = assertThrows(BizException.class, () -> controller.create(
                    Map.of("name", "越权账号", "phone", "13800000031", "roles", List.of(role)),
                    request("emp_sup", "MAINT_SUP")));
            assertEquals(1403, ex.getCode(), role);
        }
        verify(employeeMapper, never()).insert(any(Employee.class));
        verify(userRoleMapper, never()).insert(any(SysUserRole.class));
    }

    @Test
    void managerCannotDisablePlatformAdminOrCrossDepartmentAccount() {
        when(employeeMapper.selectById("emp_platform")).thenReturn(employee("emp_platform", "PLATFORM_ADMIN", "PLATFORM"));
        when(employeeMapper.selectById("emp_install")).thenReturn(employee("emp_install", "INSTALLER", "INSTALL"));

        for (String id : List.of("emp_platform", "emp_install")) {
            BizException ex = assertThrows(BizException.class,
                    () -> controller.disable(id, request("emp_mgr", "MAINT_MGR")));
            assertEquals(1403, ex.getCode(), id);
        }
        verify(employeeMapper, never()).updateById(any(Employee.class));
        verify(employeeMapper, never()).bumpScopeVersion(anyString());
    }

    @Test
    void cannotDisableSelf() {
        when(employeeMapper.selectById("emp_mgr")).thenReturn(employee("emp_mgr", "MAINT_MGR", "MAINT"));

        BizException ex = assertThrows(BizException.class,
                () -> controller.disable("emp_mgr", request("emp_mgr", "MAINT_MGR")));

        assertEquals(422, ex.getCode());
        verify(employeeMapper, never()).updateById(any(Employee.class));
        verify(employeeMapper, never()).bumpScopeVersion(anyString());
    }

    @Test
    void employeeListExposesAllRegions() {
        Employee multi = employee("emp_multi", "MAINT_TECH", "MAINT");
        multi.regionIds = List.of("reg_1", "reg_2");
        when(employeeMapper.selectList(any())).thenReturn(List.of(multi));
        RegionMapper regionMapper = mock(RegionMapper.class);
        when(regionMapper.selectList(any())).thenReturn(List.of(
                region("reg_1", "渝北区"), region("reg_2", "江北区")));
        controller.setRegionMapper(regionMapper);
        controller.setEmployeeRegionService(mock(EmployeeRegionService.class));
        when(userRoleMapper.selectList(any())).thenReturn(List.of());

        ApiResponse<List<Map<String, Object>>> resp =
                controller.list(request("emp_admin", "PLATFORM_ADMIN"));

        Map<String, Object> row = resp.getData().get(0);
        assertEquals(List.of("reg_1", "reg_2"), row.get("regionIds"));
        assertEquals(List.of("渝北区", "江北区"), row.get("regionNames"));
        assertEquals("渝北区、江北区", row.get("regionText"));
    }

    private static Region region(String id, String name) {
        Region region = new Region();
        region.id = id;
        region.name = name;
        return region;
    }

    private HttpServletRequest request(String employeeId, String role) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getAttribute(AuthInterceptor.ATTR_EMP_ID)).thenReturn(employeeId);
        when(req.getAttribute(AuthInterceptor.ATTR_ROLES)).thenReturn(Set.of(role));
        return req;
    }

    private static Employee employee(String id, String role, String department) {
        Employee employee = new Employee();
        employee.id = id;
        employee.role = role;
        employee.department = department;
        employee.enabled = true;
        employee.scopeVersion = 3;
        return employee;
    }
}
