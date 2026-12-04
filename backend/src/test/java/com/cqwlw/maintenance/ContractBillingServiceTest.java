package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractBillingPlan;
import com.cqwlw.maintenance.entity.ContractBillingReminder;
import com.cqwlw.maintenance.entity.ContractReceipt;
import com.cqwlw.maintenance.entity.ContractReceiptApply;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractBillingPlanMapper;
import com.cqwlw.maintenance.mapper.ContractBillingReminderMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptApplyMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.service.AuditLogService;
import com.cqwlw.maintenance.service.BillingSubscribePushService;
import com.cqwlw.maintenance.service.ContractBillingService;
import com.cqwlw.maintenance.util.TimeUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContractBillingServiceTest {

    private static final String CONTRACT_ID = "ct_1";

    @BeforeAll
    static void initTableInfo() {
        var assistant = new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, MaintenanceContract.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ContractBillingPlan.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ContractReceipt.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ContractReceiptApply.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ContractBillingReminder.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Message.class);
    }

    private static ContractBillingService service(MaintenanceContractMapper contractMapper,
                                                  ContractBillingPlanMapper planMapper,
                                                  ContractReceiptMapper receiptMapper,
                                                  ContractReceiptApplyMapper applyMapper) {
        return service(contractMapper, planMapper, receiptMapper, applyMapper,
                mock(BizProjectMapper.class), mock(AuditLogService.class),
                mock(ContractBillingReminderMapper.class), mock(MessageMapper.class));
    }

    private static ContractBillingService service(MaintenanceContractMapper contractMapper,
                                                  ContractBillingPlanMapper planMapper,
                                                  ContractReceiptMapper receiptMapper,
                                                  ContractReceiptApplyMapper applyMapper,
                                                  BizProjectMapper projectMapper,
                                                  AuditLogService auditLogService,
                                                  ContractBillingReminderMapper reminderMapper,
                                                  MessageMapper messageMapper) {
        ContractBillingService svc = new ContractBillingService(contractMapper, planMapper, receiptMapper,
                applyMapper, projectMapper, auditLogService);
        svc.setReminderMapper(reminderMapper);
        svc.setMessageMapper(messageMapper);
        return svc;
    }

    private static MaintenanceContract contract() {
        MaintenanceContract c = new MaintenanceContract();
        c.id = CONTRACT_ID;
        c.contractNo = "HT-2026-001";
        c.projectId = "pj_1";
        c.amount = new BigDecimal("1000.00");
        c.startDate = LocalDate.of(2026, 1, 1);
        c.endDate = LocalDate.of(2026, 3, 31);
        return c;
    }

    private static ContractBillingPlan plan(String id, int no, LocalDate due, String amount) {
        ContractBillingPlan p = new ContractBillingPlan();
        p.id = id;
        p.contractId = CONTRACT_ID;
        p.periodNo = no;
        p.periodStart = due.withDayOfMonth(1);
        p.periodEnd = due;
        p.dueDate = due;
        p.amount = new BigDecimal(amount);
        p.status = "ACTIVE";
        return p;
    }

    private static ContractReceipt receipt(String id, String amount) {
        ContractReceipt r = new ContractReceipt();
        r.id = id;
        r.contractId = CONTRACT_ID;
        r.amount = new BigDecimal(amount);
        r.payDate = LocalDate.now(TimeUtil.ZONE);
        r.createdAt = TimeUtil.now();
        return r;
    }

    private static ContractReceiptApply apply(String receiptId, String planId, String amount) {
        ContractReceiptApply a = new ContractReceiptApply();
        a.id = "bra_" + planId;
        a.receiptId = receiptId;
        a.planId = planId;
        a.amount = new BigDecimal(amount);
        return a;
    }

    private static void assertMoney(String expected, Object actual) {
        assertEquals(0, new BigDecimal(expected).compareTo((BigDecimal) actual), "金额应为 " + expected);
    }

    @Test
    void generatePlanSplitsAmountWithoutLosingCents() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        List<ContractBillingPlan> inserted = new ArrayList<>();
        when(planMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(inserted));
        org.mockito.Mockito.doAnswer(inv -> {
            inserted.add(inv.getArgument(0));
            return null;
        }).when(planMapper).insert(any(ContractBillingPlan.class));
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class));

        Map<String, Object> result = svc.generatePlan(CONTRACT_ID, Map.of("periodMonths", 1), "emp_1");

        ArgumentCaptor<ContractBillingPlan> captor = ArgumentCaptor.forClass(ContractBillingPlan.class);
        verify(planMapper, times(3)).insert(captor.capture());
        List<ContractBillingPlan> plans = captor.getAllValues();
        assertEquals(List.of(1, 2, 3), plans.stream().map(p -> p.periodNo).toList());
        assertEquals(List.of("2026-01-31", "2026-02-28", "2026-03-31"),
                plans.stream().map(p -> TimeUtil.formatDate(p.dueDate)).toList());
        assertMoney("333.33", plans.get(0).amount);
        assertMoney("333.33", plans.get(1).amount);
        assertMoney("333.34", plans.get(2).amount);
        assertEquals(3, ((List<?>) result.get("plans")).size());
    }

    @Test
    void generatePlanAnnualUsesContractStartAsDueDate() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        MaintenanceContract c = contract();
        c.endDate = LocalDate.of(2026, 12, 31);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(c);
        List<ContractBillingPlan> inserted = new ArrayList<>();
        org.mockito.Mockito.doAnswer(inv -> {
            inserted.add(inv.getArgument(0));
            return null;
        }).when(planMapper).insert(any(ContractBillingPlan.class));
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class));

        svc.generatePlan(CONTRACT_ID, Map.of("cycle", "YEAR", "dueDateAnchor", "PERIOD_START"), "emp_1");

        assertEquals(1, inserted.size());
        assertEquals("2026-01-01", TimeUtil.formatDate(inserted.get(0).periodStart));
        assertEquals("2026-12-31", TimeUtil.formatDate(inserted.get(0).periodEnd));
        assertEquals("2026-01-01", TimeUtil.formatDate(inserted.get(0).dueDate));
        assertMoney("1000.00", inserted.get(0).amount);
    }

    @Test
    void generatePlanRejectsUnknownDueDateAnchor() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        ContractBillingService svc = service(contractMapper, mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.generatePlan(CONTRACT_ID, Map.of("cycle", "YEAR", "dueDateAnchor", "END"), "emp_1"));

        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("到期日锚点"));
    }

    @Test
    void generatePlanMergesTinyTailPeriod() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        MaintenanceContract c = contract();
        c.startDate = LocalDate.of(2026, 12, 3);
        c.endDate = LocalDate.of(2027, 12, 3);
        c.amount = new BigDecimal("36000.00");
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(c);
        List<ContractBillingPlan> inserted = new ArrayList<>();
        when(planMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(inserted));
        org.mockito.Mockito.doAnswer(inv -> {
            inserted.add(inv.getArgument(0));
            return null;
        }).when(planMapper).insert(any(ContractBillingPlan.class));
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class));

        svc.generatePlan(CONTRACT_ID, Map.of("periodMonths", 3), "emp_1");

        assertEquals(4, inserted.size());
        assertEquals(List.of("2027-02-28", "2027-05-31", "2027-08-31", "2027-12-03"),
                inserted.stream().map(p -> TimeUtil.formatDate(p.dueDate)).toList());
        assertMoney("9000.00", inserted.get(0).amount);
        assertMoney("9000.00", inserted.get(3).amount);
    }

    @Test
    void generatePlanRejectsAdjustmentAfterApplied() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(planMapper.selectList(any())).thenReturn(List.of(plan("bp_1", 1, LocalDate.of(2026, 1, 31), "100")));
        when(applyMapper.selectList(any())).thenReturn(List.of(apply("rcpt_1", "bp_1", "50")));
        ContractBillingService svc = service(contractMapper, planMapper, mock(ContractReceiptMapper.class), applyMapper);

        BizException e = assertThrows(BizException.class,
                () -> svc.generatePlan(CONTRACT_ID, Map.of("cycle", "MONTH"), "emp_1"));
        assertEquals(422, e.getCode());
        assertEquals("已有核销记录，不能调整收费计划", e.getMessage());
        verify(planMapper, never()).delete(any());
    }

    @Test
    void generatePlanAllowsAfterReceiptFullyVoided() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptMapper receiptMapper = mock(ContractReceiptMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        List<ContractBillingPlan> state = new ArrayList<>(List.of(plan("bp_1", 1, LocalDate.of(2026, 1, 31), "1000")));
        when(planMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(state));
        when(applyMapper.selectList(any())).thenReturn(List.of(
                apply("rcpt_1", "bp_1", "1000"),
                apply("rcpt_void", "bp_1", "-1000")));
        org.mockito.Mockito.doAnswer(inv -> {
            state.clear();
            return 1;
        }).when(planMapper).delete(any());
        org.mockito.Mockito.doAnswer(inv -> {
            state.add(inv.getArgument(0));
            return null;
        }).when(planMapper).insert(any(ContractBillingPlan.class));
        when(receiptMapper.selectList(any())).thenReturn(List.of());
        ContractBillingService svc = service(contractMapper, planMapper, receiptMapper, applyMapper);

        svc.generatePlan(CONTRACT_ID, Map.of("periodMonths", 1), "emp_1");

        assertEquals(3, state.size());
        verify(planMapper).delete(any());
    }

    @Test
    void addReceiptAppliesEarliestDueFirstAndKeepsPrepayment() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptMapper receiptMapper = mock(ContractReceiptMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        List<ContractBillingPlan> plans = List.of(
                plan("bp_1", 1, LocalDate.of(2026, 1, 31), "100"),
                plan("bp_2", 2, LocalDate.of(2026, 2, 28), "100"));
        List<ContractReceiptApply> applies = new ArrayList<>();
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(planMapper.selectList(any())).thenReturn(plans);
        when(applyMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(applies));
        doAnswerAdd(applies, applyMapper);
        ContractBillingService svc = service(contractMapper, planMapper, receiptMapper, applyMapper);

        Map<String, Object> created = svc.addReceipt(CONTRACT_ID, Map.of(
                "amount", "250", "payDate", "2026-01-10", "payMethod", "TRANSFER"), "emp_1");

        assertEquals(List.of("bp_1", "bp_2"), applies.stream().map(a -> a.planId).toList());
        assertMoney("100", applies.get(0).amount);
        assertMoney("100", applies.get(1).amount);
        assertMoney("50", ((BigDecimal) created.get("amount")).subtract(
                applies.stream().map(a -> a.amount).reduce(BigDecimal.ZERO, BigDecimal::add)));
    }

    @Test
    void voidReceiptReversesOriginalApplies() {
        ContractReceiptMapper receiptMapper = mock(ContractReceiptMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractReceipt original = receipt("rcpt_1", "150");
        List<ContractReceiptApply> originalApplies = List.of(apply("rcpt_1", "bp_1", "100"));
        when(receiptMapper.selectById("rcpt_1")).thenReturn(original);
        when(receiptMapper.selectCount(any())).thenReturn(0L);
        when(applyMapper.selectList(any())).thenReturn(originalApplies);
        ContractBillingService svc = service(mock(MaintenanceContractMapper.class),
                mock(ContractBillingPlanMapper.class), receiptMapper, applyMapper);

        Map<String, Object> voided = svc.voidReceipt("rcpt_1", "emp_1");

        assertMoney("-150", voided.get("amount"));
        assertEquals("rcpt_1", voided.get("voidOfReceiptId"));
        ArgumentCaptor<ContractReceiptApply> captor = ArgumentCaptor.forClass(ContractReceiptApply.class);
        verify(applyMapper).insert(captor.capture());
        assertMoney("-100", captor.getValue().amount);
        assertEquals("bp_1", captor.getValue().planId);
    }

    @Test
    void summaryDerivesOverdueAndPaid() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptMapper receiptMapper = mock(ContractReceiptMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        MaintenanceContract c = contract();
        ContractBillingPlan overdue = plan("bp_1", 1, LocalDate.now(TimeUtil.ZONE).minusDays(1), "100");
        ContractBillingPlan paid = plan("bp_2", 2, LocalDate.now(TimeUtil.ZONE).plusDays(30), "100");
        ContractReceipt receipt = receipt("rcpt_1", "100");
        ContractReceiptApply apply = apply("rcpt_1", "bp_2", "100");
        when(contractMapper.selectList(null)).thenReturn(List.of(c));
        when(planMapper.selectList(any())).thenReturn(List.of(overdue, paid));
        when(receiptMapper.selectList(any())).thenReturn(List.of(receipt));
        when(applyMapper.selectList(any())).thenReturn(List.of(apply));
        ContractBillingService svc = service(contractMapper, planMapper, receiptMapper, applyMapper);

        Map<String, Object> out = svc.summary();

        assertMoney("200", out.get("receivable"));
        assertMoney("100", out.get("received"));
        assertMoney("100", out.get("owed"));
        assertMoney("100", out.get("overdue"));
        assertEquals(1, ((List<?>) out.get("overduePlans")).size());
        assertEquals(1, ((List<?>) out.get("paidPlans")).size());
        Map<?, ?> group = (Map<?, ?>) ((List<?>) out.get("groups")).get(0);
        assertEquals("OVERDUE", group.get("status"));
        assertEquals("逾期", group.get("statusText"));
    }

    @Test
    void remindWritesReminderAndSiteMessage() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        BizProject project = new BizProject();
        project.id = "pj_1";
        project.useUnitId = "uu_1";
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(projectMapper.selectById("pj_1")).thenReturn(project);
        when(reminderMapper.selectList(any())).thenReturn(List.of());
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan("bp_1", 1, LocalDate.now(TimeUtil.ZONE).minusDays(1), "100")));
        when(applyMapper.selectList(any())).thenReturn(List.of());
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), applyMapper,
                projectMapper, mock(AuditLogService.class), reminderMapper, messageMapper);

        Map<String, Object> out = svc.remind(CONTRACT_ID, Map.of("channel", "SITE_MSG"), "emp_1");

        assertEquals("uu_1", out.get("useUnitId"));
        ArgumentCaptor<ContractBillingReminder> reminderCaptor = ArgumentCaptor.forClass(ContractBillingReminder.class);
        verify(reminderMapper).insert(reminderCaptor.capture());
        assertEquals("SITE_MSG", reminderCaptor.getValue().channel);
        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(messageMapper).insert(messageCaptor.capture());
        assertEquals("uu_1", messageCaptor.getValue().useUnitId);
        assertEquals("合同缴费提醒", messageCaptor.getValue().title);
    }

    @Test
    void generatePlanRejectsTerminatedContract() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        MaintenanceContract terminated = contract();
        terminated.status = "TERMINATED";
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(terminated);
        ContractBillingService svc = service(contractMapper, mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class),
                mock(BizProjectMapper.class), mock(AuditLogService.class),
                mock(ContractBillingReminderMapper.class), mock(MessageMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.generatePlan(CONTRACT_ID, Map.of(), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("已终止"));
    }

    @Test
    void remindPushesSubscriptionAfterSiteMessage() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        BizProject project = new BizProject();
        project.id = "pj_1";
        project.useUnitId = "uu_1";
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(projectMapper.selectById("pj_1")).thenReturn(project);
        when(reminderMapper.selectList(any())).thenReturn(List.of());
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan("bp_1", 1, LocalDate.now(TimeUtil.ZONE).minusDays(1), "100")));
        when(applyMapper.selectList(any())).thenReturn(List.of());
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), applyMapper,
                projectMapper, mock(AuditLogService.class), reminderMapper, messageMapper);
        BillingSubscribePushService push = mock(BillingSubscribePushService.class);
        svc.setSubscribePushService(push);

        svc.remind(CONTRACT_ID, Map.of("channel", "SITE_MSG"), "emp_1");

        verify(push).pushForReminder(eq(CONTRACT_ID), any(), eq("uu_1"),
                eq("合同缴费提醒"), anyString(), anyString(), any());
    }

    @Test
    void remindRejectsWithin30Days() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        ContractBillingReminder last = new ContractBillingReminder();
        last.createdAt = TimeUtil.now();
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(reminderMapper.selectList(any())).thenReturn(List.of(last));
        ContractBillingService svc = service(contractMapper, mock(ContractBillingPlanMapper.class),
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class),
                mock(BizProjectMapper.class), mock(AuditLogService.class), reminderMapper, messageMapper);

        BizException e = assertThrows(BizException.class, () -> svc.remind(CONTRACT_ID, Map.of(), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("30 天内已催缴"));
        verify(reminderMapper, never()).insert(any(ContractBillingReminder.class));
        verify(messageMapper, never()).insert(any(Message.class));
    }

    @Test
    void remindRejectsWhenNoUnpaidPlan() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(reminderMapper.selectList(any())).thenReturn(List.of());
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan("bp_1", 1, LocalDate.now(TimeUtil.ZONE).minusDays(1), "100")));
        when(applyMapper.selectList(any())).thenReturn(List.of(apply("rcpt_1", "bp_1", "100")));
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), applyMapper,
                mock(BizProjectMapper.class), mock(AuditLogService.class), reminderMapper, messageMapper);

        BizException e = assertThrows(BizException.class,
                () -> svc.remind(CONTRACT_ID, Map.of("channel", "SITE_MSG"), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("没有待催缴期次"));
        verify(reminderMapper, never()).insert(any(ContractBillingReminder.class));
        verify(messageMapper, never()).insert(any(Message.class));
    }

    @Test
    void remindRejectsPlanFromAnotherContract() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(reminderMapper.selectList(any())).thenReturn(List.of());
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan("bp_1", 1, LocalDate.now(TimeUtil.ZONE).minusDays(1), "100")));
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class),
                mock(BizProjectMapper.class), mock(AuditLogService.class), reminderMapper, messageMapper);

        BizException e = assertThrows(BizException.class,
                () -> svc.remind(CONTRACT_ID, Map.of("planId", "bp_other"), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("期次"));
        verify(reminderMapper, never()).insert(any(ContractBillingReminder.class));
    }

    @Test
    void remindRejectsPaidPlan() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(reminderMapper.selectList(any())).thenReturn(List.of());
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan("bp_1", 1, LocalDate.now(TimeUtil.ZONE).minusDays(1), "100")));
        when(applyMapper.selectList(any())).thenReturn(List.of(apply("rcpt_1", "bp_1", "100")));
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), applyMapper,
                mock(BizProjectMapper.class), mock(AuditLogService.class), reminderMapper, mock(MessageMapper.class));

        BizException e = assertThrows(BizException.class,
                () -> svc.remind(CONTRACT_ID, Map.of("planId", "bp_1"), "emp_1"));
        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("已结清"));
    }

    @Test
    void generatePlanUsesCalendarMonthEnd() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        MaintenanceContract c = contract();
        c.startDate = LocalDate.of(2026, 1, 31);
        c.endDate = LocalDate.of(2026, 4, 30);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(c);
        List<ContractBillingPlan> inserted = new ArrayList<>();
        when(planMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(inserted));
        org.mockito.Mockito.doAnswer(inv -> {
            inserted.add(inv.getArgument(0));
            return null;
        }).when(planMapper).insert(any(ContractBillingPlan.class));
        ContractBillingService svc = service(contractMapper, planMapper,
                mock(ContractReceiptMapper.class), mock(ContractReceiptApplyMapper.class));

        svc.generatePlan(CONTRACT_ID, Map.of("periodMonths", 1), "emp_1");

        assertEquals(List.of("2026-01-31", "2026-02-28", "2026-03-31", "2026-04-30"),
                inserted.stream().map(p -> TimeUtil.formatDate(p.dueDate)).toList());
    }

    @Test
    void remindTextMasksAmountWithoutFullPermission() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptMapper receiptMapper = mock(ContractReceiptMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        when(contractMapper.selectById(CONTRACT_ID)).thenReturn(contract());
        when(planMapper.selectList(any())).thenReturn(List.of(
                plan("bp_1", 1, LocalDate.now(TimeUtil.ZONE).minusDays(1), "100")));
        when(receiptMapper.selectList(any())).thenReturn(List.of());
        when(applyMapper.selectList(any())).thenReturn(List.of());
        ContractBillingService svc = service(contractMapper, planMapper, receiptMapper, applyMapper);

        String masked = String.valueOf(svc.remindText(CONTRACT_ID, "bp_1", false).get("text"));
        String full = String.valueOf(svc.remindText(CONTRACT_ID, "bp_1", true).get("text"));

        assertTrue(masked.contains("金额已按权限隐藏"));
        assertFalse(masked.contains("100.00"));
        assertTrue(full.contains("100.00"));
    }

    private static void doAnswerAdd(List<ContractReceiptApply> applies, ContractReceiptApplyMapper applyMapper) {
        org.mockito.Mockito.doAnswer(inv -> {
            applies.add(inv.getArgument(0));
            return null;
        }).when(applyMapper).insert(any(ContractReceiptApply.class));
    }
}
