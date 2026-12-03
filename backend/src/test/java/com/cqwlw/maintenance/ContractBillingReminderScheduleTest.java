package com.cqwlw.maintenance;

import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractBillingPlan;
import com.cqwlw.maintenance.entity.ContractBillingReminder;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractBillingPlanMapper;
import com.cqwlw.maintenance.mapper.ContractBillingReminderMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptApplyMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.service.BillingSubscribePushService;
import com.cqwlw.maintenance.service.ContractBillingReminderSchedule;
import com.cqwlw.maintenance.util.TimeUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContractBillingReminderScheduleTest {

    @BeforeAll
    static void initTableInfo() {
        var assistant = new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, ContractBillingReminder.class);
    }

    private static MaintenanceContract contract() {
        MaintenanceContract c = new MaintenanceContract();
        c.id = "ct_1";
        c.contractNo = "HT-2026-001";
        c.projectId = "pj_1";
        c.useUnitId = "uu_1";
        return c;
    }

    private static BizProject project() {
        BizProject p = new BizProject();
        p.id = "pj_1";
        p.name = "世纪大厦";
        p.useUnitId = "uu_1";
        return p;
    }

    private static ContractBillingPlan plan(String id, int no, LocalDate due) {
        ContractBillingPlan p = new ContractBillingPlan();
        p.id = id;
        p.contractId = "ct_1";
        p.periodNo = no;
        p.dueDate = due;
        p.amount = new BigDecimal("500.00");
        return p;
    }

    private static ContractBillingReminderSchedule service(MaintenanceContractMapper contractMapper,
                                                           ContractBillingPlanMapper planMapper,
                                                           ContractReceiptApplyMapper applyMapper,
                                                           ContractBillingReminderMapper reminderMapper,
                                                           MessageMapper messageMapper,
                                                           BizProjectMapper projectMapper) {
        ContractBillingReminderSchedule svc = new ContractBillingReminderSchedule(
                contractMapper, planMapper, applyMapper, reminderMapper, messageMapper, projectMapper);
        svc.setRemindDays(7);
        return svc;
    }

    @Test
    void pushesOverduePlanAndSkipsFarFuture() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        when(contractMapper.selectList(null)).thenReturn(List.of(contract()));
        when(planMapper.selectList(null)).thenReturn(List.of(
                plan("bp_1", 1, today.minusDays(1)), plan("bp_2", 2, today.plusDays(60))));
        when(applyMapper.selectList(null)).thenReturn(List.of());
        when(reminderMapper.selectList(any())).thenReturn(List.of());
        when(projectMapper.selectList(null)).thenReturn(List.of(project()));
        ContractBillingReminderSchedule svc = service(contractMapper, planMapper, applyMapper,
                reminderMapper, messageMapper, projectMapper);

        int pushed = svc.sweepOnce();

        assertEquals(1, pushed);
        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(messageMapper).insert(messageCaptor.capture());
        assertEquals("uu_1", messageCaptor.getValue().useUnitId);
        assertEquals("合同欠费提醒", messageCaptor.getValue().title);
        assertTrue(messageCaptor.getValue().content.contains("HT-2026-001"));
        verify(reminderMapper).insert(any(ContractBillingReminder.class));
    }

    @Test
    void skipsPlanAlreadyRemindedToday() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        ContractBillingReminder sent = new ContractBillingReminder();
        sent.contractId = "ct_1";
        sent.planId = "bp_1";
        sent.createdAt = TimeUtil.now();
        when(contractMapper.selectList(null)).thenReturn(List.of(contract()));
        when(planMapper.selectList(null)).thenReturn(List.of(plan("bp_1", 1, today.minusDays(1))));
        when(applyMapper.selectList(null)).thenReturn(List.of());
        when(reminderMapper.selectList(any())).thenReturn(List.of(sent));
        when(projectMapper.selectList(null)).thenReturn(List.of(project()));
        ContractBillingReminderSchedule svc = service(contractMapper, planMapper, applyMapper,
                reminderMapper, messageMapper, projectMapper);

        assertEquals(0, svc.sweepOnce());
        verify(messageMapper, never()).insert(any(Message.class));
    }

    @Test
    void sweepPushesSubscriptionAfterPersisting() {
        MaintenanceContractMapper contractMapper = mock(MaintenanceContractMapper.class);
        ContractBillingPlanMapper planMapper = mock(ContractBillingPlanMapper.class);
        ContractReceiptApplyMapper applyMapper = mock(ContractReceiptApplyMapper.class);
        ContractBillingReminderMapper reminderMapper = mock(ContractBillingReminderMapper.class);
        MessageMapper messageMapper = mock(MessageMapper.class);
        BizProjectMapper projectMapper = mock(BizProjectMapper.class);
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        when(contractMapper.selectList(null)).thenReturn(List.of(contract()));
        when(planMapper.selectList(null)).thenReturn(List.of(plan("bp_1", 1, today.minusDays(1))));
        when(applyMapper.selectList(null)).thenReturn(List.of());
        when(reminderMapper.selectList(any())).thenReturn(List.of());
        when(projectMapper.selectList(null)).thenReturn(List.of(project()));
        BillingSubscribePushService push = mock(BillingSubscribePushService.class);
        when(push.pushForReminder(any(), any(), any(), any(), any(), any(), any())).thenReturn(1);
        ContractBillingReminderSchedule svc = service(contractMapper, planMapper, applyMapper,
                reminderMapper, messageMapper, projectMapper);
        svc.setSubscribePushService(push);

        svc.sweep();

        verify(push).pushForReminder(eq("ct_1"), eq("bp_1"), eq("uu_1"),
                eq("合同欠费提醒"), anyString(), anyString(), any());
    }
}
