package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.service.ClientLoginService;
import com.cqwlw.maintenance.service.WxAuthService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.impl.DefaultClaims;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthMePermissionStatesTest {

    @Test
    void meReturnsRolesAndTriStatePermissions() {
        EmployeeMapper employees = mock(EmployeeMapper.class);
        JwtService jwt = mock(JwtService.class);
        Claims claims = new DefaultClaims(Map.of("sub", "emp_1"));
        when(jwt.verify("t")).thenReturn(claims);

        Employee employee = new Employee();
        employee.id = "emp_1";
        employee.name = "张伟";
        employee.role = "MAINT_TECH";
        employee.roleText = "维保人员";
        when(employees.selectById("emp_1")).thenReturn(employee);

        UserRoleService roles = mock(UserRoleService.class);
        when(roles.canonicalRolesOf("emp_1", "MAINT_TECH")).thenReturn(java.util.Set.of("MAINT_TECH"));

        PermissionService permissionService = mock(PermissionService.class);
        when(permissionService.capabilities()).thenReturn(List.of("checklist:fill", "handover:view", "handover:create"));
        when(permissionService.state("MAINT_TECH", "checklist:fill")).thenReturn(PermissionMatrix.TriState.Y);
        when(permissionService.state("MAINT_TECH", "handover:view")).thenReturn(PermissionMatrix.TriState.C);
        when(permissionService.state("MAINT_TECH", "handover:create")).thenReturn(PermissionMatrix.TriState.DENY);

        AuthController controller = new AuthController(employees, jwt, mock(WxAuthService.class),
                mock(ClientLoginService.class), roles);
        controller.setPermissionService(permissionService);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer t");
        request.setAttribute(AuthInterceptor.ATTR_ROLE, "MAINT_TECH");
        request.setAttribute(AuthInterceptor.ATTR_ROLES, java.util.Set.of("MAINT_TECH"));

        Map<String, Object> data = controller.me(request).getData();
        assertEquals(List.of("MAINT_TECH"), data.get("roles"));
        @SuppressWarnings("unchecked")
        Map<String, String> permissions = (Map<String, String>) data.get("permissions");
        assertEquals("Y", permissions.get("checklist:fill"));
        assertEquals("C", permissions.get("handover:view"));
        assertFalse(permissions.containsKey("handover:create"));
        assertEquals("EMPLOYEE", data.get("principalType"));
    }
}
