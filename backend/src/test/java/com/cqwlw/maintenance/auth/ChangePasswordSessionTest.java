package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.service.ClientLoginService;
import com.cqwlw.maintenance.service.WxAuthService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 员工自助改密后必须吊销旧会话：旧 token 立即失效，强制重新登录。 */
class ChangePasswordSessionTest {

    private final BCryptPasswordEncoder enc = new BCryptPasswordEncoder();

    @Test
    void changePasswordRevokesEmployeeSessions() {
        EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
        JwtService jwtService = mock(JwtService.class);
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("emp_1");
        when(jwtService.verify("jwt-token")).thenReturn(claims);

        Employee user = new Employee();
        user.id = "emp_1";
        user.passwordHash = enc.encode("old123");
        user.sessionId = "sess_mp";
        user.sessionAdmin = "sess_admin";
        when(employeeMapper.selectById("emp_1")).thenReturn(user);

        AuthController controller = new AuthController(employeeMapper, jwtService,
                mock(WxAuthService.class), mock(ClientLoginService.class), mock(UserRoleService.class));
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getHeader("Authorization")).thenReturn("Bearer jwt-token");

        ApiResponse<Map<String, Object>> resp = controller.changePassword(req,
                Map.of("oldPassword", "old123", "newPassword", "new456"));

        assertEquals(0, resp.getCode());
        // 口令落库 + 清两端会话 + 递增 scopeVersion（旧 token 即时失效）
        verify(employeeMapper).updateById(user);
        verify(employeeMapper).clearSessions("emp_1");
        verify(employeeMapper).bumpScopeVersion("emp_1");
    }
}
