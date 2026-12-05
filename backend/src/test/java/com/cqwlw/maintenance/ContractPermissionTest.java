package com.cqwlw.maintenance;

import com.cqwlw.maintenance.auth.PermissionInterceptor;
import com.cqwlw.maintenance.auth.StaticPermissionService;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.controller.ContractController;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.service.ContractService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.method.HandlerMethod;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ContractPermissionTest {

    private final ContractService contractService = mock(ContractService.class);
    private final ContractController controller = new ContractController(contractService);
    private final PermissionInterceptor interceptor = new PermissionInterceptor(new StaticPermissionService());

    private static MockHttpServletRequest request(String method, String role) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setMethod(method);
        req.setAttribute("role", role);
        return req;
    }

    private HandlerMethod handler(String name, Class<?>... params) throws NoSuchMethodException {
        return new HandlerMethod(controller, ContractController.class.getDeclaredMethod(name, params));
    }

    private void allow(String method, String role, String name, Class<?>... params) throws Exception {
        interceptor.preHandle(request(method, role), null, handler(name, params));
    }

    private void deny(String method, String role, String name, Class<?>... params) {
        assertThrows(BizException.class,
                () -> interceptor.preHandle(request(method, role), null, handler(name, params)));
    }

    /** 安装经理可读项目合同，但不能建合同 */
    @Test
    void installManagerCanReadButNotWrite() throws Exception {
        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        allow("GET", "INST_PM", "list", HttpServletRequest.class);
        assertEquals(1, controller.list(request("GET", "INST_PM")).getData().size());

        deny("POST", "INST_PM", "create", Map.class, HttpServletRequest.class);
    }

    /** 维保商务可建合同 */
    @Test
    void maintenanceBizCanWrite() throws Exception {
        when(contractService.create(org.mockito.ArgumentMatchers.any())).thenReturn(new MaintenanceContract());
        allow("POST", "MAINT_BIZ", "create", Map.class, HttpServletRequest.class);
        assertEquals(0, controller.create(java.util.Map.of("contractNo", "HT-1"),
                request("POST", "MAINT_BIZ")).getCode());
    }

    @Test
    void workerAndUnitAdminCannotRead() throws Exception {
        deny("GET", "MAINT_TECH", "list", HttpServletRequest.class);
        deny("GET", "CLIENT_ADMIN", "list", HttpServletRequest.class);
    }

    @Test
    void leaderAndSupervisorCanReadWithMaskedAmount() throws Exception {
        when(contractService.listView()).thenAnswer(inv -> new ArrayList<>(List.of(row("100"))));
        for (String role : List.of("LEADER", "MAINT_SUP")) {
            allow("GET", role, "list", HttpServletRequest.class);
            Map<String, Object> out = controller.list(request("GET", role)).getData().get(0);
            assertNull(out.get("amount"), role + " 金额应脱敏");
            assertEquals(true, out.get("amountMasked"));
        }
        for (String role : List.of("LEADER", "MAINT_SUP")) {
            deny("POST", role, "create", Map.class, HttpServletRequest.class);
        }
    }

    @Test
    void maintenanceManagerCanWriteAndSeesFullAmount() throws Exception {
        when(contractService.create(org.mockito.ArgumentMatchers.any())).thenReturn(new MaintenanceContract());
        allow("POST", "MAINT_MGR", "create", Map.class, HttpServletRequest.class);
        assertEquals(0, controller.create(Map.of("contractNo", "HT-1"),
                request("POST", "MAINT_MGR")).getCode());

        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        allow("GET", "MAINT_MGR", "list", HttpServletRequest.class);
        Map<String, Object> out = controller.list(request("GET", "MAINT_MGR")).getData().get(0);
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) out.get("amount")));
        assertEquals(false, out.get("amountMasked"));
    }

    @Test
    void maintenanceBizAmountIsMasked() throws Exception {
        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        allow("GET", "MAINT_BIZ", "list", HttpServletRequest.class);
        Map<String, Object> out = controller.list(request("GET", "MAINT_BIZ")).getData().get(0);
        assertNull(out.get("amount"));
        assertEquals(true, out.get("amountMasked"));
    }

    @Test
    void adminSeesFullAmount() throws Exception {
        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        allow("GET", "PLATFORM_ADMIN", "list", HttpServletRequest.class);
        Map<String, Object> out = controller.list(request("GET", "PLATFORM_ADMIN")).getData().get(0);
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) out.get("amount")));
    }

    private static Map<String, Object> row(String amount) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", "ct_1");
        row.put("amount", new BigDecimal(amount));
        return row;
    }
}
