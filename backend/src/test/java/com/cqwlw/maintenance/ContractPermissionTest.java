package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.controller.ContractController;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.service.ContractService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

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

    private static MockHttpServletRequest request(String role) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setAttribute("role", role);
        return req;
    }

    /** 安装经理可读项目合同，但不能建合同 */
    @Test
    void installManagerCanReadButNotWrite() {
        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        assertEquals(1, controller.list(request("INSTALL_MANAGER")).getData().size());

        BizException ex = assertThrows(BizException.class,
                () -> controller.create(java.util.Map.of("contractNo", "HT-1"), request("INSTALL_MANAGER")));
        assertEquals(403, ex.getCode());
    }

    /** 维保商务可建合同 */
    @Test
    void maintenanceBizCanWrite() {
        when(contractService.create(org.mockito.ArgumentMatchers.any())).thenReturn(new MaintenanceContract());
        assertEquals(0, controller.create(java.util.Map.of("contractNo", "HT-1"), request("MAINT_BIZ")).getCode());
    }

    @Test
    void workerCannotReadButUnitAdminCan() {
        assertEquals(403, assertThrows(BizException.class,
                () -> controller.list(request("WORKER"))).getCode());
        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        assertEquals(0, controller.list(request("UNIT_ADMIN")).getCode());
    }

    @Test
    void leaderAndSupervisorCanReadWithMaskedAmount() {
        when(contractService.listView()).thenAnswer(inv -> new ArrayList<>(List.of(row("100"))));
        for (String role : List.of("LEADER", "MAINT_SUP")) {
            Map<String, Object> out = controller.list(request(role)).getData().get(0);
            assertNull(out.get("amount"), role + " 金额应脱敏");
            assertEquals(true, out.get("amountMasked"));
        }
        for (String role : List.of("LEADER", "MAINT_SUP")) {
            assertEquals(403, assertThrows(BizException.class,
                    () -> controller.create(Map.of("contractNo", "HT-1"), request(role))).getCode());
        }
    }

    @Test
    void maintenanceManagerCanWriteAndSeesFullAmount() {
        when(contractService.create(org.mockito.ArgumentMatchers.any())).thenReturn(new MaintenanceContract());
        assertEquals(0, controller.create(Map.of("contractNo", "HT-1"), request("MAINT_MGR")).getCode());

        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        Map<String, Object> out = controller.list(request("MAINT_MGR")).getData().get(0);
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) out.get("amount")));
        assertEquals(false, out.get("amountMasked"));
    }

    @Test
    void maintenanceBizAmountIsMasked() {
        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        Map<String, Object> out = controller.list(request("MAINT_BIZ")).getData().get(0);
        assertNull(out.get("amount"));
        assertEquals(true, out.get("amountMasked"));
    }

    @Test
    void adminSeesFullAmount() {
        when(contractService.listView()).thenReturn(new ArrayList<>(List.of(row("100"))));
        Map<String, Object> out = controller.list(request("ADMIN")).getData().get(0);
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) out.get("amount")));
    }

    private static Map<String, Object> row(String amount) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", "ct_1");
        row.put("amount", new BigDecimal(amount));
        return row;
    }
}
