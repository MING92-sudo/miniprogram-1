package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ContractLedgerAmountMaskTest {

    private final MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
    private final com.cqwlw.maintenance.mapper.ContractElevatorMapper contractElevatorMapper =
            mock(com.cqwlw.maintenance.mapper.ContractElevatorMapper.class);

    @BeforeAll
    static void initTableInfo() {
        // LambdaQueryWrapper 需要 TableInfo 缓存（纯 Mockito 单测无 MyBatis 环境，手动初始化一次）
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""), MaintenanceContract.class);
    }

    private HttpServletRequest request(Set<String> roles) {
        HttpServletRequest req = mock(HttpServletRequest.class);
        when(req.getAttribute(AuthInterceptor.ATTR_ROLES)).thenReturn(roles);
        return req;
    }

    private MaintenanceContract contract() {
        MaintenanceContract c = new MaintenanceContract();
        c.id = "ct_1";
        c.contractNo = "HT-2026-01";
        c.projectId = "pj_1";
        c.amount = new BigDecimal("120000");
        c.startDate = LocalDate.of(2026, 1, 1);
        c.endDate = LocalDate.of(2027, 1, 1);
        c.status = "ACTIVE";
        return c;
    }

    /** MAINT_SUP（contract:view=C 仅期与台量）+ 异常混合 CLIENT_ADMIN → 金额必须掩码（修复前被 FULL_AMOUNT 放全量） */
    @Test
    void clientAdminNoLongerUnmasksAmount() {
        when(contractMapper.selectList(any())).thenReturn(List.of(contract()));
        List<Map<String, Object>> rows = new ContractLedgerController(contractMapper, contractElevatorMapper)
                .list(request(Set.of("MAINT_SUP", "CLIENT_ADMIN"))).getData();
        assertEquals(Boolean.TRUE, rows.get(0).get("amountMasked"));
        assertNull(rows.get(0).get("amount"));
    }

    /** 经理/平台完整金额口径逐条不变 */
    @Test
    void maintMgrKeepsFullAmount() {
        when(contractMapper.selectList(any())).thenReturn(List.of(contract()));
        List<Map<String, Object>> rows = new ContractLedgerController(contractMapper, contractElevatorMapper)
                .list(request(Set.of("MAINT_MGR"))).getData();
        assertEquals(Boolean.FALSE, rows.get(0).get("amountMasked"));
        assertEquals(new BigDecimal("120000"), rows.get(0).get("amount"));
    }

    /** 周期 = 起止日期拼接；台量按 contract_elevator 关联聚合 */
    @Test
    void rowIncludesCycleAndUnits() {
        when(contractMapper.selectList(any())).thenReturn(List.of(contract()));
        com.cqwlw.maintenance.entity.ContractElevator ce1 = new com.cqwlw.maintenance.entity.ContractElevator();
        ce1.contractId = "ct_1";
        com.cqwlw.maintenance.entity.ContractElevator ce2 = new com.cqwlw.maintenance.entity.ContractElevator();
        ce2.contractId = "ct_1";
        com.cqwlw.maintenance.entity.ContractElevator other = new com.cqwlw.maintenance.entity.ContractElevator();
        other.contractId = "ct_other";
        when(contractElevatorMapper.selectList(null)).thenReturn(List.of(ce1, ce2, other));

        List<Map<String, Object>> rows = new ContractLedgerController(contractMapper, contractElevatorMapper)
                .list(request(Set.of("MAINT_MGR"))).getData();

        assertEquals("2026-01-01 ~ 2027-01-01", rows.get(0).get("cycle"));
        assertEquals(2L, rows.get(0).get("units"));
    }

    @Test
    void rowIncludesProjectDimension() {
        when(contractMapper.selectList(any())).thenReturn(List.of(contract()));
        BizProject p = new BizProject();
        p.id = "pj_1";
        p.name = "世纪大厦";
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(projectMapper.selectBatchIds(any())).thenReturn(List.of(p));
        ContractLedgerController controller = new ContractLedgerController(contractMapper, contractElevatorMapper);
        controller.setProjectMapper(projectMapper);

        List<Map<String, Object>> rows = controller.list(request(Set.of("MAINT_MGR"))).getData();
        assertEquals("pj_1", rows.get(0).get("projectId"));
        assertEquals("世纪大厦", rows.get(0).get("projectName"));
    }
}
