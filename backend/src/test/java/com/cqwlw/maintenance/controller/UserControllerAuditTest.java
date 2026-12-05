package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.SysAuditLog;
import com.cqwlw.maintenance.entity.SysUserRole;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.SysUserRoleMapper;
import com.cqwlw.maintenance.service.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 角色变更属于高敏感操作，必须写业务审计（含变更前后角色，绝不能含口令）。 */
class UserControllerAuditTest {

    private final EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
    private final SysUserRoleMapper userRoleMapper = mock(SysUserRoleMapper.class);
    private final AuditLogService audit = mock(AuditLogService.class);
    private UserController controller;

    @BeforeEach
    void setUp() {
        controller = new UserController(employeeMapper, userRoleMapper);
        controller.setAuditLogService(audit);
    }

    @Test
    void assignRolesWritesAuditWithTargetAndRoleList() {
        Employee target = new Employee();
        target.id = "emp_target";
        target.role = "MAINT_TECH";
        when(employeeMapper.selectById("emp_target")).thenReturn(target);

        ApiResponse<Map<String, Object>> resp = controller.assignRoles("emp_target",
                Map.of("roles", List.of("MAINT_SUP")), request("emp_admin", "PLATFORM_ADMIN"));

        assertEquals(0, resp.getCode());
        ArgumentCaptor<SysAuditLog> cap = ArgumentCaptor.forClass(SysAuditLog.class);
        verify(audit).append(cap.capture());
        SysAuditLog entry = cap.getValue();
        assertEquals("emp_admin", entry.actorId);
        assertTrue(entry.action.contains("ASSIGN_ROLES"), "action 应标识角色变更: " + entry.action);
        assertEquals("emp_target", entry.target);
        assertTrue(entry.beforeSnap.contains("MAINT_TECH"));
        assertTrue(entry.afterSnap.contains("MAINT_SUP"));
        assertFalse(String.valueOf(entry.beforeSnap + entry.afterSnap).toLowerCase().contains("password"));
    }

    private HttpServletRequest request(String employeeId, String role) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getAttribute(AuthInterceptor.ATTR_EMP_ID)).thenReturn(employeeId);
        when(req.getAttribute(AuthInterceptor.ATTR_ROLES)).thenReturn(Set.of(role));
        when(req.getRemoteAddr()).thenReturn("127.0.0.1");
        return req;
    }
}
