package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractElevator;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractElevatorMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.service.ContractService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContractServiceTest {

    @BeforeAll
    static void initTableInfo() {
        var assistant = new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, MaintenanceContract.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ContractElevator.class);
    }

    @Test
    void v83AddsLifecycleColumns() throws Exception {
        ClassPathResource migration = new ClassPathResource("db/migration/V83__contract_lifecycle.sql");
        assertTrue(migration.exists(), "缺少 V83 合同生命周期迁移");
        String sql = new String(migration.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(sql.contains("terminate_date"));
        assertTrue(sql.contains("terminate_reason"));
        assertTrue(sql.contains("remark"));
    }

    private static ContractService service(MaintenanceContractMapper contractMapper,
                                           ContractElevatorMapper contractElevatorMapper,
                                           BizProjectMapper projectMapper,
                                           ElevatorMapper elevatorMapper) {
        ContractService svc = new ContractService(contractMapper, contractElevatorMapper);
        svc.setProjectMapper(projectMapper);
        svc.setElevatorMapper(elevatorMapper);
        return svc;
    }

    private static BizProject project() {
        BizProject p = new BizProject();
        p.id = "pj_1";
        p.name = "世纪大厦";
        p.useUnitId = "uu_1";
        return p;
    }

    private static MaintenanceContract contract() {
        MaintenanceContract c = new MaintenanceContract();
        c.id = "ct_1";
        c.contractNo = "HT-2026-001";
        c.projectId = "pj_1";
        c.useUnitId = "uu_1";
        c.startDate = LocalDate.now();
        c.endDate = LocalDate.now().plusDays(365);
        c.status = "ACTIVE";
        return c;
    }

    private static Elevator elevator(String id, String projectName) {
        Elevator e = new Elevator();
        e.id = id;
        e.projectName = projectName;
        return e;
    }

    private static ContractElevator link(String contractId, String elevatorId) {
        ContractElevator ce = new ContractElevator();
        ce.id = "ce_1";
        ce.contractId = contractId;
        ce.elevatorId = elevatorId;
        return ce;
    }

    private static Map<String, Object> body(String contractNo, Object elevatorIds) {
        Map<String, Object> b = new HashMap<>();
        b.put("contractNo", contractNo);
        b.put("projectId", "pj_1");
        b.put("startDate", LocalDate.now().toString());
        b.put("endDate", LocalDate.now().plusDays(365).toString());
        b.put("elevatorIds", elevatorIds);
        b.put("amount", "1000");
        return b;
    }

    @Test
    void createRejectsDuplicateContractNo() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(contractMapper.selectCount(any())).thenReturn(1L);
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, mock(ElevatorMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.create(body("HT-2026-001", null)));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("合同号已存在"));
        verify(contractMapper, never()).insert(any(MaintenanceContract.class));
    }

    @Test
    void createRejectsMissingAmount() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(contractMapper.selectCount(any())).thenReturn(0L);
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, mock(ElevatorMapper.class));
        Map<String, Object> b = body("HT-2026-002", null);
        b.remove("amount");

        BizException e = assertThrows(BizException.class, () -> svc.create(b));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("金额"));
    }

    @Test
    void rejectsContractStartingAfterFilingDate() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, mock(ElevatorMapper.class));

        Map<String, Object> b = body("HT-2026-001", null);
        b.put("startDate", LocalDate.now().plusDays(1).toString());
        BizException e = assertThrows(BizException.class, () -> svc.create(b));
        assertEquals(422, e.getCode(), "合同起始日晚于建档日应拒绝");
        verify(contractMapper, never()).insert(any(MaintenanceContract.class));
    }

    @Test
    void rejectsActiveContractForSameProject() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper contractElevatorMapper = mock(ContractElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_1", "世纪大厦")));
        // 每次 create 先查合同号、再查项目生效合同：0,0（首单）→ 0,1（第二单项目冲突）
        when(contractMapper.selectCount(any())).thenReturn(0L, 0L, 0L, 1L);
        ContractService svc = service(contractMapper, contractElevatorMapper, projectMapper, elevatorMapper);

        svc.create(body("HT-2026-001", List.of("el_1")));
        BizException e = assertThrows(BizException.class,
                () -> svc.create(body("HT-2026-002", List.of("el_1"))));
        assertEquals(422, e.getCode(), "同项目已有生效合同应拒绝");
        assertEquals("项目已有生效合同", e.getMessage());

        ArgumentCaptor<MaintenanceContract> captor = ArgumentCaptor.forClass(MaintenanceContract.class);
        verify(contractMapper, times(1)).insert(captor.capture());
        assertEquals("pj_1", captor.getValue().projectId);
        assertEquals("uu_1", captor.getValue().useUnitId, "使用单位应从项目抄快照");
    }

    @Test
    void allowsNewContractWhenProjectContractExpired() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(contractMapper.selectCount(any())).thenReturn(0L);
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, mock(ElevatorMapper.class));

        MaintenanceContract c = svc.create(body("HT-2026-RENEW", null));
        assertEquals("pj_1", c.projectId);
        verify(contractMapper, times(1)).insert(any(MaintenanceContract.class));
        ArgumentCaptor<BizProject> projectCaptor = ArgumentCaptor.forClass(BizProject.class);
        verify(projectMapper).updateById(projectCaptor.capture());
        assertEquals(c.id, projectCaptor.getValue().contractId);
        assertEquals(c.endDate.toString(), projectCaptor.getValue().contractEndDate);
    }

    @Test
    void rejectsCrossProjectElevator() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_9", "蓝湾国际")));
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, elevatorMapper);

        BizException e = assertThrows(BizException.class,
                () -> svc.create(body("HT-2026-003", List.of("el_9"))));
        assertEquals(422, e.getCode(), "跨项目挂电梯应拒绝");
        verify(contractMapper, never()).insert(any(MaintenanceContract.class));
    }

    @Test
    void listViewIncludesProjectName() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(contractMapper.selectList(any())).thenReturn(List.of(contract()));
        when(projectMapper.selectBatchIds(any())).thenReturn(List.of(project()));
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, mock(ElevatorMapper.class));

        Map<String, Object> row = svc.listView().get(0);
        assertEquals("pj_1", row.get("projectId"));
        assertEquals("世纪大厦", row.get("projectName"));
    }

    @Test
    void getViewIncludesElevators() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper contractElevatorMapper = mock(ContractElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(contract());
        when(projectMapper.selectBatchIds(any())).thenReturn(List.of(project()));
        when(contractElevatorMapper.selectList(any())).thenReturn(List.of(link("ct_1", "el_1")));
        ContractService svc = service(contractMapper, contractElevatorMapper,
                projectMapper, mock(ElevatorMapper.class));

        Map<String, Object> view = svc.getView("ct_1");
        assertEquals("世纪大厦", view.get("projectName"));
        assertEquals(List.of("el_1"), view.get("elevators"));
    }

    @Test
    void getActiveContractByElevatorStillMatchesLinkedContract() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper contractElevatorMapper = mock(ContractElevatorMapper.class);
        when(contractElevatorMapper.selectList(any())).thenReturn(List.of(link("ct_1", "el_1")));
        when(contractMapper.selectList(any())).thenReturn(List.of(contract()));
        ContractService svc = service(contractMapper, contractElevatorMapper,
                mock(BizProjectMapper.class), mock(ElevatorMapper.class));

        assertNotNull(svc.getActiveContractByElevator("el_1"));
    }
}
