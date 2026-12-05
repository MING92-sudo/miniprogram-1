package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.entity.SysAuditLog;
import com.cqwlw.maintenance.entity.WorkOrder;
import com.cqwlw.maintenance.mapper.CompanyMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.HandoverOrderMapper;
import com.cqwlw.maintenance.mapper.InspectRecordMapper;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.mapper.SysParamMapper;
import com.cqwlw.maintenance.mapper.UseUnitMapper;
import com.cqwlw.maintenance.mapper.WorkOrderMapper;
import com.cqwlw.maintenance.service.AuditLogService;
import com.cqwlw.maintenance.service.CheckinThresholdService;
import com.cqwlw.maintenance.service.ChecklistService;
import com.cqwlw.maintenance.service.EmployeeScopeService;
import com.cqwlw.maintenance.service.FileStorageService;
import com.cqwlw.maintenance.service.PlatformReportService;
import com.cqwlw.maintenance.service.WorkOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 管理端人工派单：仅未认领 PENDING 可原子指定主维保，落败/非法人选零副作用。 */
class WorkOrderAssignTest {

    private static final String ORDER = "wo_assign";
    private static final String ELEVATOR = "el_assign";

    private WorkOrderMapper orderMapper;
    private EmployeeMapper employeeMapper;
    private ElevatorMapper elevatorMapper;
    private MessageMapper messageMapper;
    private AuditLogService auditLogService;
    private WorkOrderService service;
    private WorkOrder order;
    private AppProperties props;

    @BeforeEach
    void setUp() {
        orderMapper = mock(WorkOrderMapper.class);
        when(orderMapper.update(any(), any())).thenReturn(1);
        elevatorMapper = mock(ElevatorMapper.class);
        employeeMapper = mock(EmployeeMapper.class);
        messageMapper = mock(MessageMapper.class);
        auditLogService = mock(AuditLogService.class);
        props = new AppProperties();
        props.setJwtSecret("unit-test-secret-key-0123456789-abcdefghijk");
        service = new WorkOrderService(orderMapper, elevatorMapper, mock(UseUnitMapper.class),
                employeeMapper, mock(CompanyMapper.class), mock(MaintainRecordMapper.class),
                mock(FaultMapper.class), mock(InspectRecordMapper.class), mock(HandoverOrderMapper.class),
                messageMapper, mock(ChecklistService.class), mock(PlatformReportService.class),
                new EmployeeScopeService(employeeMapper),
                new CheckinThresholdService(mock(SysParamMapper.class), props),
                mock(FileStorageService.class), TxTestSupport.noopTx(), props);
        service.setAuditLogService(auditLogService);

        order = new WorkOrder();
        order.id = ORDER;
        order.elevatorId = ELEVATOR;
        order.orderNo = "WB20261206001";
        order.workType = "半月保";
        order.status = "PENDING";
        order.regionId = "rg_yubei";

        Elevator elevator = new Elevator();
        elevator.id = ELEVATOR;
        elevator.elevatorCode = "DT001";
        elevator.insideNumber = "1#梯";
        when(elevatorMapper.selectById(ELEVATOR)).thenReturn(elevator);
        when(orderMapper.selectById(ORDER)).thenReturn(order);
    }

    private Employee worker(String role, String platformId, boolean enabled) {
        Employee e = new Employee();
        e.id = "emp_zhang";
        e.name = "张伟";
        e.role = role;
        e.platformId = platformId;
        e.enabled = enabled;
        e.regionId = "rg_yubei";
        when(employeeMapper.selectById("emp_zhang")).thenReturn(e);
        return e;
    }

    @Test
    void assignUnclaimedPendingSetsPrincipalAndStaysPending() {
        worker("MAINT_TECH", "pid_zhang", true);
        when(orderMapper.assignUnclaimedOrder(ORDER, "张伟", "pid_zhang")).thenReturn(1);

        Map<String, Object> r = service.assignPrincipal(ORDER, "emp_zhang", "区域无人认领", "emp_sup");

        assertEquals("张伟", r.get("workerName"));
        assertEquals("pid_zhang", r.get("workerPlatformId"));
        assertEquals("PENDING", r.get("status"));
        assertEquals("张伟", order.workerName);
        assertEquals("pid_zhang", order.workerPlatformId);
        assertEquals("PENDING", order.status, "派单不得改变状态，签到仍是唯一开工动作");
        ArgumentCaptor<SysAuditLog> audit = ArgumentCaptor.forClass(SysAuditLog.class);
        verify(auditLogService).append(audit.capture());
        assertEquals("order:assign-principal", audit.getValue().action);
        assertEquals("区域无人认领", audit.getValue().reason);
        verify(messageMapper).insert(any(Message.class));
    }

    @Test
    void assignOrderWithAssistantRejected() {
        order.assistantName = "李四";
        worker("MAINT_TECH", "pid_zhang", true);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "改派", "emp_sup"));

        assertEquals(422, e.getCode());
        verify(orderMapper, never()).assignUnclaimedOrder(anyString(), anyString(), anyString());
        verify(auditLogService, never()).append(any());
    }

    @Test
    void assignProcessingOrderRejected() {
        order.status = "PROCESSING";
        worker("MAINT_TECH", "pid_zhang", true);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "改派", "emp_sup"));

        assertEquals(422, e.getCode());
        verify(orderMapper, never()).assignUnclaimedOrder(anyString(), anyString(), anyString());
    }

    @Test
    void assignWorkerWithoutPlatformIdRejected() {
        worker("MAINT_TECH", null, true);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("平台人员登记"), e.getMessage());
    }

    @Test
    void assignDisabledWorkerRejected() {
        worker("MAINT_TECH", "pid_zhang", false);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        assertEquals(422, e.getCode());
    }

    @Test
    void assignNonMaintRoleRejected() {
        worker("INSTALLER", "pid_zhang", true);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        assertEquals(422, e.getCode());
    }

    @Test
    void assignLeaderRejected() {
        worker("LEADER", "pid_lead", true);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        assertEquals(422, e.getCode());
        verify(orderMapper, never()).assignUnclaimedOrder(anyString(), anyString(), anyString());
    }

    @Test
    void assignExpiredCertificationRejected() {
        Employee w = worker("MAINT_TECH", "pid_zhang", true);
        w.workEndDate = "2026-12-01";
        order.planTime = java.time.LocalDateTime.of(2026, 12, 6, 9, 0);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        assertEquals(1007, e.getCode());
        assertTrue(e.getMessage().contains("证件有效期"), e.getMessage());
        verify(orderMapper, never()).assignUnclaimedOrder(anyString(), anyString(), anyString());
    }

    @Test
    void assignOverlongReasonRejected() {
        worker("MAINT_TECH", "pid_zhang", true);
        String reason = "a".repeat(256);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", reason, "emp_sup"));

        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("255"), e.getMessage());
        verify(orderMapper, never()).assignUnclaimedOrder(anyString(), anyString(), anyString());
    }

    @Test
    void assignRegionRequiredWithoutRegionRejected() {
        props.setRegionRequired(true);
        order.regionId = null;
        worker("MAINT_TECH", "pid_zhang", true);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("区域"), e.getMessage());
        verify(orderMapper, never()).assignUnclaimedOrder(anyString(), anyString(), anyString());
    }

    @Test
    void assignUnknownWorkerRejected() {
        when(employeeMapper.selectById("emp_missing")).thenReturn(null);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_missing", "派单", "emp_sup"));

        assertEquals(1404, e.getCode());
    }

    @Test
    void assignBlankReasonRejected() {
        worker("MAINT_TECH", "pid_zhang", true);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "  ", "emp_sup"));

        assertEquals(422, e.getCode());
    }

    @Test
    void assignCrossRegionWorkerAllowed() {
        Employee w = worker("MAINT_TECH", "pid_zhang", true);
        w.regionId = "rg_jiangbei";
        when(orderMapper.assignUnclaimedOrder(ORDER, "张伟", "pid_zhang")).thenReturn(1);

        Map<String, Object> r = service.assignPrincipal(ORDER, "emp_zhang", "区域无人认领", "emp_sup");

        assertEquals("pid_zhang", r.get("workerPlatformId"), "跨区域派单必须放行");
    }

    @Test
    void assignLosesRaceRejected() {
        worker("MAINT_TECH", "pid_zhang", true);
        WorkOrder fresh = new WorkOrder();
        fresh.id = ORDER;
        fresh.status = "PROCESSING";
        fresh.workerName = "李四";
        fresh.workerPlatformId = "pid_li";
        when(orderMapper.selectById(ORDER)).thenReturn(order, fresh);
        when(orderMapper.assignUnclaimedOrder(ORDER, "张伟", "pid_zhang")).thenReturn(0);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        assertEquals(422, e.getCode());
        assertTrue(e.getMessage().contains("李四"), e.getMessage());
    }

    @Test
    void auditFailureBlocksWrite() {
        worker("MAINT_TECH", "pid_zhang", true);
        doThrow(new IllegalStateException("audit down")).when(auditLogService).append(any());

        assertThrows(IllegalStateException.class,
                () -> service.assignPrincipal(ORDER, "emp_zhang", "派单", "emp_sup"));

        verify(orderMapper, never()).assignUnclaimedOrder(anyString(), anyString(), anyString());
    }
}
