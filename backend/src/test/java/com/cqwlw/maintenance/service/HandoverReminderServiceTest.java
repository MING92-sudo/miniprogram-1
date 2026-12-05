package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.HandoverOrder;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.HandoverOrderMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HandoverReminderServiceTest {

    @Test
    void remindsStaleOrderToCurrentRoleOnce() {
        HandoverOrderMapper orders = mock(HandoverOrderMapper.class);
        EmployeeMapper employees = mock(EmployeeMapper.class);
        MessageDeliveryService delivery = mock(MessageDeliveryService.class);
        AppProperties props = new AppProperties();
        props.setHandoverRemindDays(7);

        HandoverOrder o = new HandoverOrder();
        o.id = "ho_1";
        o.handoverNo = "YJ-202612-001";
        o.status = "PENDING_INST_REVIEW";
        o.projectName = "测试项目";
        o.createdAt = TimeUtil.now().minusDays(10);
        when(orders.selectList(any())).thenReturn(List.of(o));
        when(orders.update(any(), any())).thenReturn(1);

        Employee mgr = new Employee();
        mgr.id = "emp_mgr";
        mgr.role = "INST_MGR";
        mgr.enabled = true;
        when(employees.selectList(any())).thenReturn(List.of(mgr));

        HandoverReminderService service = new HandoverReminderService(orders, employees, delivery, props);
        assertEquals(1, service.remindStale());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> targets = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<Message> message = ArgumentCaptor.forClass(Message.class);
        verify(delivery).sendToEmployees(message.capture(), targets.capture());
        assertEquals(List.of("emp_mgr"), targets.getValue());
        assertEquals("移交单超时提醒", message.getValue().title);
    }

    @Test
    void skipsRecentlyRemindedOrder() {
        HandoverOrderMapper orders = mock(HandoverOrderMapper.class);
        EmployeeMapper employees = mock(EmployeeMapper.class);
        MessageDeliveryService delivery = mock(MessageDeliveryService.class);
        AppProperties props = new AppProperties();

        HandoverOrder o = new HandoverOrder();
        o.id = "ho_1";
        o.status = "PENDING_INST_REVIEW";
        o.createdAt = TimeUtil.now().minusDays(10);
        o.lastRemindedAt = TimeUtil.now().minusHours(1);
        when(orders.selectList(any())).thenReturn(List.of(o));

        HandoverReminderService service = new HandoverReminderService(orders, employees, delivery, props);
        assertEquals(0, service.remindStale());
        verify(delivery, never()).sendToEmployees(any(), anyCollection());
    }
}
