package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractBillingPlan;
import com.cqwlw.maintenance.entity.ContractElevator;
import com.cqwlw.maintenance.entity.ContractReceiptApply;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractBillingPlanMapper;
import com.cqwlw.maintenance.mapper.ContractBillingReminderMapper;
import com.cqwlw.maintenance.mapper.ContractElevatorMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptApplyMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.service.AuditLogService;
import com.cqwlw.maintenance.service.ContractService;
import com.cqwlw.maintenance.service.LedgerService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

    private static ContractService lifecycleService(MaintenanceContractMapper contractMapper,
                                                     ContractElevatorMapper contractElevatorMapper,
                                                     BizProjectMapper projectMapper,
                                                     ElevatorMapper elevatorMapper,
                                                     ContractReceiptApplyMapper applyMapper,
                                                     ContractBillingPlanMapper planMapper,
                                                     ContractBillingReminderMapper reminderMapper,
                                                     AuditLogService auditLogService) {
        ContractService svc = service(contractMapper, contractElevatorMapper, projectMapper, elevatorMapper);
        svc.setApplyMapper(applyMapper);
        svc.setPlanMapper(planMapper);
        svc.setReminderMapper(reminderMapper);
        svc.setAuditLogService(auditLogService);
        return svc;
    }

    private static MaintenanceContract editableContract() {
        MaintenanceContract c = contract();
        c.amount = new BigDecimal("1000.00");
        return c;
    }

    private static ContractBillingPlan plan(String id) {
        ContractBillingPlan p = new ContractBillingPlan();
        p.id = id;
        p.contractId = "ct_1";
        return p;
    }

    private static ContractReceiptApply apply(String planId, String amount) {
        ContractReceiptApply a = new ContractReceiptApply();
        a.id = "a_" + amount;
        a.planId = planId;
        a.amount = new BigDecimal(amount);
        return a;
    }

    private static ContractService updateService(MaintenanceContract contract,
                                                  ContractBillingPlanMapper planMapper,
                                                  ContractReceiptApplyMapper applyMapper,
                                                  ContractBillingReminderMapper reminderMapper) {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(contract);
        when(contractMapper.selectCount(any())).thenReturn(0L);
        return lifecycleService(contractMapper, mock(ContractElevatorMapper.class), mock(BizProjectMapper.class),
                mock(ElevatorMapper.class), applyMapper, planMapper, reminderMapper, mock(AuditLogService.class));
    }

    @Test
    void updateChangesEditableFields() {
        ContractService svc = updateService(editableContract(), mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        Map<String, Object> out = svc.update("ct_1", Map.of("remark", "修正"), "emp_1");

        MaintenanceContract updated = (MaintenanceContract) out.get("contract");
        assertEquals("HT-2026-001", updated.contractNo);
        assertEquals("修正", updated.remark);
        assertEquals(false, out.get("planReset"));
    }

    @Test
    void updateRejectsContractNoChange() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(editableContract());
        ContractService svc = lifecycleService(contractMapper, mock(ContractElevatorMapper.class),
                mock(BizProjectMapper.class), mock(ElevatorMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingPlanMapper.class),
                mock(ContractBillingReminderMapper.class), mock(AuditLogService.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.update("ct_1", Map.of("contractNo", "HT-DUP"), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("系统生成"));
        verify(contractMapper, never()).updateById(any(MaintenanceContract.class));
    }

    @Test
    void updateFreezesAmountWhenNetAppliedNonZero() {
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        when(planMapper.selectList(any())).thenReturn(List.of(plan("bp_1")));
        when(applyMapper.selectList(any())).thenReturn(List.of(apply("bp_1", "100.00")));
        ContractService svc = updateService(editableContract(), planMapper, applyMapper,
                mock(ContractBillingReminderMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.update("ct_1", Map.of("amount", "2000"), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("已有收款核销"));
        verify(planMapper, never()).delete(any());
    }

    @Test
    void updateAllowsAmountWhenNetAppliedZero() {
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        when(planMapper.selectList(any())).thenReturn(List.of(plan("bp_1")));
        when(applyMapper.selectList(any())).thenReturn(List.of(
                apply("bp_1", "100.00"), apply("bp_1", "-100.00")));
        when(reminderMapper.selectCount(any())).thenReturn(0L);
        ContractService svc = updateService(editableContract(), planMapper, applyMapper, reminderMapper);

        Map<String, Object> out = svc.update("ct_1", Map.of("amount", "2000"), "emp_1");

        assertEquals(true, out.get("planReset"));
        verify(planMapper).delete(any());
    }

    @Test
    void updateRejectsPlanResetWhenReminderExists() {
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        when(planMapper.selectList(any())).thenReturn(List.of(plan("bp_1")));
        when(applyMapper.selectList(any())).thenReturn(List.of(
                apply("bp_1", "100.00"), apply("bp_1", "-100.00")));
        when(reminderMapper.selectCount(any())).thenReturn(1L);
        ContractService svc = updateService(editableContract(), planMapper, applyMapper, reminderMapper);

        BizException e = assertThrows(BizException.class,
                () -> svc.update("ct_1", Map.of("amount", "2000"), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("催缴记录"));
        verify(planMapper, never()).delete(any());
    }

    @Test
    void updateRejectsTerminatedContract() {
        MaintenanceContract c = editableContract();
        c.status = "TERMINATED";
        ContractService svc = updateService(c, mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.update("ct_1", Map.of("remark", "x"), "emp_1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void updateRestrictsExpiredAmountAndDates() {
        MaintenanceContract c = editableContract();
        c.startDate = LocalDate.now().minusDays(30);
        c.endDate = LocalDate.now().minusDays(1);
        ContractService svc = updateService(c, mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.update("ct_1", Map.of("amount", "2000"), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("续签"));

        Map<String, Object> ok = svc.update("ct_1", Map.of("remark", "只改备注"), "emp_1");
        assertEquals("只改备注", ((MaintenanceContract) ok.get("contract")).remark);
    }

    @Test
    void terminateSetsStatusAndFields() {
        MaintenanceContract c = editableContract();
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(c);
        ContractService svc = lifecycleService(contractMapper, mock(ContractElevatorMapper.class),
                mock(BizProjectMapper.class), mock(ElevatorMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingPlanMapper.class),
                mock(ContractBillingReminderMapper.class), mock(AuditLogService.class));

        MaintenanceContract out = svc.terminate("ct_1",
                Map.of("terminateDate", LocalDate.now().toString(), "reason", "客户解约"), "emp_1");

        assertEquals("TERMINATED", out.status);
        assertEquals("客户解约", out.terminateReason);
        assertEquals("emp_1", out.terminatedBy);
        assertNotNull(out.terminateDate);
        verify(contractMapper).updateById(c);
    }

    @Test
    void terminateRejectsAlreadyTerminated() {
        MaintenanceContract c = editableContract();
        c.status = "TERMINATED";
        ContractService svc = updateService(c, mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.terminate("ct_1", Map.of("reason", "x"), "emp_1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void terminateRejectsDateBeforeStart() {
        ContractService svc = updateService(editableContract(), mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.terminate("ct_1", Map.of(
                        "terminateDate", LocalDate.now().minusDays(1).toString(), "reason", "x"), "emp_1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void terminateRejectsFutureDateWithinContract() {
        ContractService svc = updateService(editableContract(), mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.terminate("ct_1", Map.of(
                        "terminateDate", LocalDate.now().plusDays(1).toString(), "reason", "x"), "emp_1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void terminateRejectsDateAfterEnd() {
        ContractService svc = updateService(editableContract(), mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.terminate("ct_1", Map.of(
                        "terminateDate", LocalDate.now().plusDays(400).toString(), "reason", "x"), "emp_1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void terminateKeepsBillingPlansAndReminders() {
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(editableContract());
        ContractService svc = lifecycleService(contractMapper, mock(ContractElevatorMapper.class),
                mock(BizProjectMapper.class), mock(ElevatorMapper.class),
                mock(ContractReceiptApplyMapper.class), planMapper, reminderMapper, mock(AuditLogService.class));

        svc.terminate("ct_1", Map.of("reason", "x"), "emp_1");

        verify(planMapper, never()).delete(any());
        verify(reminderMapper, never()).delete(any());
    }

    @Test
    void updateAllowsExpiredRemarkWhenAmountAndDatesUnchanged() {
        MaintenanceContract c = editableContract();
        c.startDate = LocalDate.now().minusDays(30);
        c.endDate = LocalDate.now().minusDays(1);
        ContractService svc = updateService(c, mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingReminderMapper.class));

        Map<String, Object> out = svc.update("ct_1", Map.of(
                "startDate", c.startDate.toString(),
                "endDate", c.endDate.toString(),
                "amount", c.amount.toString(),
                "remark", "补备注"), "emp_1");

        assertEquals("补备注", ((MaintenanceContract) out.get("contract")).remark);
    }

    @Test
    void updateWithNullElevatorIdsKeepsLinks() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper linkMapper = mock(ContractElevatorMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(editableContract());
        ContractService svc = lifecycleService(contractMapper, linkMapper, mock(BizProjectMapper.class),
                mock(ElevatorMapper.class), mock(ContractReceiptApplyMapper.class),
                mock(ContractBillingPlanMapper.class), mock(ContractBillingReminderMapper.class),
                mock(AuditLogService.class));
        Map<String, Object> b = new HashMap<>();
        b.put("elevatorIds", null);

        svc.update("ct_1", b, "emp_1");

        verify(linkMapper, never()).delete(any());
    }

    @Test
    void derivedStatusReturnsTerminated() {
        assertEquals("TERMINATED", ContractService.derivedStatus("TERMINATED",
                LocalDate.now().plusDays(10), LocalDate.now()));
    }

    @Test
    void derivedStatusReturnsExpiredWhenEndBeforeToday() {
        assertEquals("EXPIRED", ContractService.derivedStatus("ACTIVE",
                LocalDate.now().minusDays(1), LocalDate.now()));
    }

    @Test
    void derivedStatusReturnsActive() {
        assertEquals("ACTIVE", ContractService.derivedStatus("ACTIVE",
                LocalDate.now().plusDays(1), LocalDate.now()));
    }

    @Test
    void updateReplacesElevatorLinksWhenProvided() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        ContractElevatorMapper linkMapper = mock(ContractElevatorMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(editableContract());
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_1", "世纪大厦")));
        ContractService svc = lifecycleService(contractMapper, linkMapper, projectMapper, elevatorMapper,
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingPlanMapper.class),
                mock(ContractBillingReminderMapper.class), mock(AuditLogService.class));

        svc.update("ct_1", Map.of("elevatorIds", List.of("el_1")), "emp_1");

        verify(linkMapper).delete(any());
        verify(linkMapper).insert(any(ContractElevator.class));
    }

    @Test
    void updateWithEmptyElevatorIdsClearsLinks() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ContractElevatorMapper linkMapper = mock(ContractElevatorMapper.class);
        when(contractMapper.selectById("ct_1")).thenReturn(editableContract());
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        ContractService svc = lifecycleService(contractMapper, linkMapper, projectMapper, mock(ElevatorMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingPlanMapper.class),
                mock(ContractBillingReminderMapper.class), mock(AuditLogService.class));

        svc.update("ct_1", Map.of("elevatorIds", List.of()), "emp_1");

        verify(linkMapper).delete(any());
        verify(linkMapper, never()).insert(any(ContractElevator.class));
    }

    private static ContractService renewService(MaintenanceContract old, BizProject project,
                                                 List<ContractElevator> links,
                                                 long duplicateCount) {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ContractElevatorMapper elevatorLinkMapper = mock(ContractElevatorMapper.class);
        when(contractMapper.selectById(old.id)).thenReturn(old);
        when(contractMapper.selectCount(any())).thenReturn(duplicateCount);
        when(projectMapper.selectById(old.projectId)).thenReturn(project);
        when(elevatorLinkMapper.selectList(any())).thenReturn(links);
        return lifecycleService(contractMapper, elevatorLinkMapper, projectMapper, mock(ElevatorMapper.class),
                mock(ContractReceiptApplyMapper.class), mock(ContractBillingPlanMapper.class),
                mock(ContractBillingReminderMapper.class), mock(AuditLogService.class));
    }

    private static Map<String, Object> renewBody(String contractNo, LocalDate start, LocalDate end) {
        return Map.of(
                "contractNo", contractNo,
                "startDate", start.toString(),
                "endDate", end.toString(),
                "amount", "2000");
    }

    @Test
    void renewCreatesNewActiveContractAndInheritsElevators() {
        MaintenanceContract old = editableContract();
        old.id = "ct_1";
        old.projectId = "pj_1";
        ContractService svc = renewService(old, project(),
                List.of(link("ct_1", "el_1"), link("ct_1", "el_2")), 0L);

        MaintenanceContract out = svc.renew("ct_1",
                renewBody("HT-RENEW", old.endDate.plusDays(1), old.endDate.plusYears(1)), "emp_1");

        assertTrue(out.contractNo.matches("WB-\\d{6}-001"));
        assertEquals("pj_1", out.projectId);
        assertEquals("uu_1", out.useUnitId);
        assertEquals("ACTIVE", out.status);
    }

    @Test
    void renewStartDateNotBeforeTodayWhenOldContractExpired() {
        MaintenanceContract old = editableContract();
        old.id = "ct_1";
        old.projectId = "pj_1";
        old.startDate = LocalDate.now().minusDays(200);
        old.endDate = LocalDate.now().minusDays(100);
        ContractService svc = renewService(old, project(), List.of(), 0L);

        BizException e = assertThrows(BizException.class,
                () -> svc.renew("ct_1", renewBody("x", old.endDate.plusDays(1),
                        old.endDate.plusYears(1)), "emp_1"));
        assertEquals(422, e.getCode());

        LocalDate today = LocalDate.now();
        MaintenanceContract out = svc.renew("ct_1",
                renewBody("x", today, today.plusYears(1)), "emp_1");
        assertEquals(today, out.startDate);
    }

    @Test
    void renewRejectsTerminatedOldContract() {
        MaintenanceContract old = editableContract();
        old.id = "ct_1";
        old.projectId = "pj_1";
        old.status = "TERMINATED";
        ContractService svc = renewService(old, project(), List.of(), 0L);

        BizException e = assertThrows(BizException.class,
                () -> svc.renew("ct_1", renewBody("HT-RENEW", old.endDate.plusDays(1),
                        old.endDate.plusYears(1)), "emp_1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void renewRejectsWhenOldContractIsNotProjectCurrent() {
        MaintenanceContract old = editableContract();
        old.id = "ct_1";
        old.projectId = "pj_1";
        BizProject project = project();
        project.contractId = "ct_other";
        ContractService svc = renewService(old, project, List.of(), 0L);

        BizException e = assertThrows(BizException.class,
                () -> svc.renew("ct_1", renewBody("HT-RENEW", old.endDate.plusDays(1),
                        old.endDate.plusYears(1)), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("项目当前合同"));
    }

    @Test
    void renewStartDateMustBeAtLeastOldEndPlusOne() {
        MaintenanceContract old = editableContract();
        old.id = "ct_1";
        old.projectId = "pj_1";
        ContractService svc = renewService(old, project(), List.of(), 0L);

        BizException e = assertThrows(BizException.class,
                () -> svc.renew("ct_1", renewBody("HT-RENEW", old.endDate,
                        old.endDate.plusYears(1)), "emp_1"));
        assertEquals(422, e.getCode());
    }

    @Test
    void renewAllowsFutureStartDate() {
        MaintenanceContract old = editableContract();
        old.id = "ct_1";
        old.projectId = "pj_1";
        ContractService svc = renewService(old, project(), List.of(), 0L);

        LocalDate start = old.endDate.plusDays(30);
        MaintenanceContract out = svc.renew("ct_1",
                renewBody("HT-RENEW", start, start.plusYears(1)), "emp_1");
        assertEquals(start, out.startDate);
    }

    @Test
    void renewIgnoresClientContractNo() {
        MaintenanceContract old = editableContract();
        old.id = "ct_1";
        old.projectId = "pj_1";
        ContractService svc = renewService(old, project(), List.of(), 0L);

        MaintenanceContract out = svc.renew("ct_1",
                renewBody("CLIENT-CHOSEN", old.endDate.plusDays(1), old.endDate.plusYears(1)), "emp_1");

        assertTrue(out.contractNo.matches("WB-\\d{6}-001"));
    }

    @Test
    void createAutoGeneratesContractNo() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(contractMapper.selectCount(any())).thenReturn(0L);
        when(contractMapper.selectList(any())).thenReturn(List.of());
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, mock(ElevatorMapper.class));

        svc.create(body("ignored-client-no", null));

        ArgumentCaptor<MaintenanceContract> captor = ArgumentCaptor.forClass(MaintenanceContract.class);
        verify(contractMapper).insert(captor.capture());
        assertTrue(captor.getValue().contractNo.matches("WB-\\d{6}-001"));
    }

    @Test
    void createContinuesAfterThreeDigitSequence() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        String month = LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
        MaintenanceContract last = new MaintenanceContract();
        last.contractNo = "WB-" + month + "-999";
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(contractMapper.selectCount(any())).thenReturn(0L);
        when(contractMapper.selectList(any())).thenReturn(List.of(last));
        ContractService svc = service(contractMapper, mock(ContractElevatorMapper.class),
                projectMapper, mock(ElevatorMapper.class));

        svc.create(body("ignored", null));

        ArgumentCaptor<MaintenanceContract> captor = ArgumentCaptor.forClass(MaintenanceContract.class);
        verify(contractMapper).insert(captor.capture());
        assertEquals("WB-" + month + "-1000", captor.getValue().contractNo);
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
    void createWithProjectBackfillsElevatorProjectId() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper ceMapper = mock(ContractElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        Elevator legacy = elevator("el_1", "世纪大厦");
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(elevatorMapper.selectList(any())).thenReturn(List.of(legacy));
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(legacy));
        when(elevatorMapper.selectById("el_1")).thenReturn(elevator("el_1", "世纪大厦"));
        when(contractMapper.selectCount(any())).thenReturn(0L);
        when(contractMapper.selectList(any())).thenReturn(List.of());
        ContractService svc = service(contractMapper, ceMapper, projectMapper, elevatorMapper);

        svc.create(body("ignored", null));

        ArgumentCaptor<Elevator> ec = ArgumentCaptor.forClass(Elevator.class);
        verify(elevatorMapper).updateById(ec.capture());
        assertEquals("pj_1", ec.getValue().projectId);
        assertEquals("世纪大厦", ec.getValue().projectName);
        verify(ceMapper).insert(any(ContractElevator.class));
    }

    @Test
    void createWithoutProjectBuildsProjectAndBindsElevators() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper ceMapper = mock(ContractElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        LedgerService ledgerService = mock(LedgerService.class);
        when(ledgerService.createProject(any(), any())).thenReturn(project());
        when(projectMapper.selectList(any())).thenReturn(List.of());
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_1", "世纪大厦")));
        when(elevatorMapper.selectCount(any())).thenReturn(1L);
        when(ceMapper.selectList(any())).thenReturn(List.of());
        when(contractMapper.selectCount(any())).thenReturn(0L);
        when(contractMapper.selectList(any())).thenReturn(List.of());
        ContractService svc = service(contractMapper, ceMapper, projectMapper, elevatorMapper);
        svc.setLedgerService(ledgerService);

        Map<String, Object> b = new HashMap<>();
        b.put("useUnitId", "uu_1");
        b.put("name", "世纪大厦");
        b.put("maintOrgId", "dept_1");
        b.put("elevatorIds", List.of("el_1"));
        b.put("startDate", LocalDate.now().toString());
        b.put("endDate", LocalDate.now().plusDays(365).toString());
        b.put("amount", "1000");
        MaintenanceContract c = svc.create(b);

        assertEquals("pj_1", c.projectId);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> pc = ArgumentCaptor.forClass(Map.class);
        verify(ledgerService).createProject(pc.capture(), eq("contract:auto"));
        assertEquals("dept_1", pc.getValue().get("maintOrgId"), "维保部门应透传给项目建档");
        ArgumentCaptor<Elevator> ec = ArgumentCaptor.forClass(Elevator.class);
        verify(elevatorMapper).updateById(ec.capture());
        assertEquals("pj_1", ec.getValue().projectId);
        ArgumentCaptor<MaintenanceContract> cc = ArgumentCaptor.forClass(MaintenanceContract.class);
        verify(contractMapper).insert(cc.capture());
        assertEquals("uu_1", cc.getValue().useUnitId);
    }

    @Test
    void createWithoutProjectAlwaysBuildsSeparateProjectForSameUnit() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper ceMapper = mock(ContractElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        LedgerService ledgerService = mock(LedgerService.class);
        BizProject p1 = project();
        BizProject p2 = new BizProject();
        p2.id = "pj_2";
        p2.name = "世纪大厦";
        p2.useUnitId = "uu_1";
        when(ledgerService.createProject(any(), any())).thenReturn(p1, p2);
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_1", "世纪大厦")));
        when(elevatorMapper.selectCount(any())).thenReturn(1L);
        when(ceMapper.selectList(any())).thenReturn(List.of());
        when(contractMapper.selectCount(any())).thenReturn(0L);
        when(contractMapper.selectList(any())).thenReturn(List.of());
        ContractService svc = service(contractMapper, ceMapper, projectMapper, elevatorMapper);
        svc.setLedgerService(ledgerService);

        Map<String, Object> b1 = new HashMap<>();
        b1.put("useUnitId", "uu_1");
        b1.put("name", "世纪大厦");
        b1.put("elevatorIds", List.of("el_1"));
        b1.put("startDate", LocalDate.now().toString());
        b1.put("endDate", LocalDate.now().plusDays(365).toString());
        b1.put("amount", "1000");
        MaintenanceContract c1 = svc.create(b1);

        Map<String, Object> b2 = new HashMap<>(b1);
        b2.put("elevatorIds", List.of("el_2"));
        b2.put("endDate", LocalDate.now().plusDays(700).toString());
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_2", "世纪大厦")));
        MaintenanceContract c2 = svc.create(b2);

        assertEquals("pj_1", c1.projectId);
        assertEquals("pj_2", c2.projectId);
        verify(ledgerService, times(2)).createProject(any(), any());
        assertNotEquals(c1.endDate, c2.endDate, "两个项目维保期可不同");
    }

    @Test
    void createWithoutProjectRejectsElevatorWithActiveContract() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper ceMapper = mock(ContractElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        LedgerService ledgerService = mock(LedgerService.class);
        when(ledgerService.createProject(any(), any())).thenReturn(project());
        when(projectMapper.selectList(any())).thenReturn(List.of());
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_1", "世纪大厦")));
        ContractElevator link = new ContractElevator();
        link.id = "ce_old";
        link.contractId = "ct_old";
        link.elevatorId = "el_1";
        when(ceMapper.selectList(any())).thenReturn(List.of(link));
        MaintenanceContract old = new MaintenanceContract();
        old.id = "ct_old";
        old.status = "ACTIVE";
        old.endDate = LocalDate.now().plusDays(30);
        when(contractMapper.selectBatchIds(any())).thenReturn(List.of(old));
        ContractService svc = service(contractMapper, ceMapper, projectMapper, elevatorMapper);
        svc.setLedgerService(ledgerService);

        Map<String, Object> b = new HashMap<>();
        b.put("useUnitId", "uu_1");
        b.put("name", "世纪大厦");
        b.put("elevatorIds", List.of("el_1"));
        b.put("startDate", LocalDate.now().toString());
        b.put("endDate", LocalDate.now().plusDays(365).toString());
        b.put("amount", "1000");
        BizException e = assertThrows(BizException.class, () -> svc.create(b));
        assertEquals("电梯已有生效合同", e.getMessage());
        verify(elevatorMapper, never()).updateById(any(Elevator.class));
        verify(contractMapper, never()).insert(any(MaintenanceContract.class));
    }

    @Test
    void createWithProjectRejectsElevatorOccupiedByOtherActiveContract() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractElevatorMapper ceMapper = mock(ContractElevatorMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ElevatorMapper elevatorMapper = mock(ElevatorMapper.class);
        when(projectMapper.selectById("pj_1")).thenReturn(project());
        when(elevatorMapper.selectBatchIds(any())).thenReturn(List.of(elevator("el_1", "世纪大厦")));
        ContractElevator link = new ContractElevator();
        link.id = "ce_old";
        link.contractId = "ct_old";
        link.elevatorId = "el_1";
        when(ceMapper.selectList(any())).thenReturn(List.of(link));
        MaintenanceContract other = new MaintenanceContract();
        other.id = "ct_old";
        other.status = "ACTIVE";
        other.endDate = LocalDate.now().plusDays(30);
        when(contractMapper.selectBatchIds(any())).thenReturn(List.of(other));
        // 项目自身无生效合同，但电梯已被其他项目合同占用
        when(contractMapper.selectCount(any())).thenReturn(0L);
        ContractService svc = service(contractMapper, ceMapper, projectMapper, elevatorMapper);

        BizException e = assertThrows(BizException.class, () -> svc.create(body("HT-2026-001", List.of("el_1"))));
        assertEquals("电梯已有生效合同", e.getMessage());
        verify(contractMapper, never()).insert(any(MaintenanceContract.class));
        verify(ceMapper, never()).insert(any(ContractElevator.class));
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
        // 每次 create 只查项目生效合同：首单 0，第二单 1
        when(contractMapper.selectCount(any())).thenReturn(0L, 1L);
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
