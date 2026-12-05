package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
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
import com.cqwlw.maintenance.service.CheckinThresholdService;
import com.cqwlw.maintenance.service.ChecklistService;
import com.cqwlw.maintenance.service.EmployeeScopeService;
import com.cqwlw.maintenance.service.FileStorageService;
import com.cqwlw.maintenance.service.PlatformReportService;
import com.cqwlw.maintenance.service.WorkOrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 配合人候选/指定链路：区域校验、改选清签名、指定即自动登记签到（不再受理配合人手动签到）。 */
class WorkOrderPartnerTest {

    private static final String ORDER = "wo_partner";
    private static final String ELEVATOR = "el_partner";

    private WorkOrderMapper orderMapper;
    private ElevatorMapper elevatorMapper;
    private EmployeeMapper employeeMapper;
    private TxTestSupport.CapturingTx tx;
    private WorkOrderService service;
    private WorkOrder order;
    private Elevator elevator;

    @BeforeEach
    void setUp() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""), WorkOrder.class);
        orderMapper = mock(WorkOrderMapper.class);
        elevatorMapper = mock(ElevatorMapper.class);
        employeeMapper = mock(EmployeeMapper.class);
        AppProperties props = new AppProperties();
        tx = TxTestSupport.capturingTx();
        service = new WorkOrderService(orderMapper, elevatorMapper, mock(UseUnitMapper.class),
                employeeMapper, mock(CompanyMapper.class), mock(MaintainRecordMapper.class),
                mock(FaultMapper.class), mock(InspectRecordMapper.class), mock(HandoverOrderMapper.class),
                mock(MessageMapper.class), mock(ChecklistService.class), mock(PlatformReportService.class),
                new EmployeeScopeService(employeeMapper),
                new CheckinThresholdService(mock(SysParamMapper.class), props),
                mock(FileStorageService.class), tx.template, props);

        // 已认领工单：张三主维保、区域快照 rg_yubei、未指派配合人
        order = new WorkOrder();
        order.id = ORDER;
        order.elevatorId = ELEVATOR;
        order.status = "PROCESSING";
        order.regionId = "rg_yubei";
        order.workerName = "张三";
        order.workerPlatformId = "pid_zhang";
        when(orderMapper.selectById(ORDER)).thenReturn(order);
        when(orderMapper.update(any(), any())).thenReturn(1);

        // 无坐标电梯：默认不触发围栏，测试聚焦配合人链路；距离用例自行补坐标
        elevator = new Elevator();
        elevator.id = ELEVATOR;
        when(elevatorMapper.selectById(ELEVATOR)).thenReturn(elevator);

        stub(emp("emp_zhang", "张三", "pid_zhang", "rg_yubei", "13800000001"));
        stub(emp("emp_wang", "王五", "pid_wang", "rg_yubei", "13800000002"));
        stub(emp("emp_zhao", "赵六", "pid_zhao", "rg_jiangbei", "13800000003"));
        // privileged 管理员（越过归属谓词）用于"非指定人冒签"场景
        Employee admin = emp("emp_admin", "管理员", "pid_admin", "rg_yubei", "13800000009");
        admin.role = "PLATFORM_ADMIN";
        stub(admin);
    }

    private static Employee emp(String id, String name, String platformId, String regionId, String phone) {
        Employee e = new Employee();
        e.id = id;
        e.name = name;
        e.role = "MAINT_TECH";
        e.platformId = platformId;
        e.regionId = regionId;
        e.phone = phone;
        return e;
    }

    private void stub(Employee e) {
        when(employeeMapper.selectById(e.id)).thenReturn(e);
    }

    private static Map<String, Object> assistantBody(double lat, double lng) {
        Map<String, Object> b = new HashMap<>();
        b.put("role", "ASSISTANT");
        b.put("latitude", String.valueOf(lat));
        b.put("longitude", String.valueOf(lng));
        return b;
    }

    @Test
    void partnerCandidatesSameRegionOnly() {
        Employee noPid = emp("emp_qian", "钱七", null, "rg_yubei", "13800000004");
        Employee disabled = emp("emp_sun", "孙八", "pid_sun", "rg_yubei", "13800000005");
        disabled.enabled = false;
        when(employeeMapper.selectList(any())).thenReturn(List.of(
                emp("emp_zhang", "张三", "pid_zhang", "rg_yubei", "13800000001"),
                emp("emp_wang", "王五", "pid_wang", "rg_yubei", "13800000002"),
                emp("emp_zhao", "赵六", "pid_zhao", "rg_jiangbei", "13800000003"),
                noPid, disabled));

        Map<String, Object> r = service.partnerCandidates(ORDER, "emp_zhang");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) r.get("list");
        assertEquals(1, list.size(), "候选只含同区域+持平台ID+在职+非主维保的王五");
        Map<String, Object> c = list.get(0);
        assertEquals("emp_wang", c.get("id"));
        assertEquals("王五", c.get("name"));
        assertEquals("pid_wang", c.get("platformId"));
        assertEquals("13800000002", c.get("phone"));
    }

    @Test
    void assignPartnerRejectsOutOfRegion() {
        BizException e = assertThrows(BizException.class,
                () -> service.assignPartner(ORDER, Map.of("employeeId", "emp_zhao"), "emp_zhang"));
        assertEquals(422, e.getCode(), "跨区域候选人服务端复核必须 422（不信任前端列表）");
        assertNull(order.assistantPlatformId, "复核拦截不得落库");
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
    }

    @Test
    void reassignAfterAutoCheckinOverwritesJsonAndClearsSignature() {
        order.assistantName = "旧配合人";
        order.assistantPlatformId = "pid_old";
        order.assistantCheckinExtraJson = "{\"role\":\"ASSISTANT\",\"autoAssigned\":true}";
        order.assistantSignatureFileId = "file_old_signature";

        Map<String, Object> r = service.assignPartner(ORDER, Map.of("employeeId", "emp_wang"), "emp_zhang");

        assertEquals(Boolean.TRUE, r.get("ok"));
        assertEquals("王五", order.assistantName);
        assertEquals("pid_wang", order.assistantPlatformId);
        assertTrue(order.assistantCheckinExtraJson.contains("autoAssigned"), order.assistantCheckinExtraJson);
        assertTrue(order.assistantCheckinExtraJson.contains("ASSISTANT_AUTO_ASSIGNED"), order.assistantCheckinExtraJson);
        assertNull(order.assistantSignatureFileId);
        verify(orderMapper).clearAssistantSignature(ORDER);
    }

    @Test
    void assignPartnerStoresAssistant() {
        Map<String, Object> r = service.assignPartner(ORDER, Map.of("employeeId", "emp_wang"), "emp_zhang");

        assertEquals(Boolean.TRUE, r.get("ok"));
        assertEquals("王五", order.assistantName);
        assertEquals("pid_wang", order.assistantPlatformId);
        verify(orderMapper).update(any(), any());
    }

    @Test
    void reassignPartnerClearsPreviousSignature() {
        order.assistantName = "旧配合人";
        order.assistantPlatformId = "pid_old";
        order.assistantSignatureFileId = "file_old_signature";
        order.assistantSignatureAt = java.time.LocalDateTime.now();

        service.assignPartner(ORDER, Map.of("employeeId", "emp_wang"), "emp_zhang");

        assertEquals("王五", order.assistantName);
        assertNull(order.assistantSignatureFileId);
        assertNull(order.assistantSignatureAt);
        assertTrue(tx.committed, "改选配合人与清旧签名必须处在同一事务");
        verify(orderMapper).update(any(), any());
        verify(orderMapper).clearAssistantSignature(ORDER);
    }

    @Test
    void staleChecklistSaveCannotRevertPartnerOrSignature() {
        order.assistantName = "配合人A";
        order.assistantPlatformId = "pid_a";
        order.assistantSignatureFileId = "file_a_signature";
        order.assistantSignatureAt = java.time.LocalDateTime.now();
        service.assignPartner(ORDER, Map.of("employeeId", "emp_wang"), "emp_zhang");
        assertEquals("pid_wang", order.assistantPlatformId);
        assertNull(order.assistantSignatureFileId);

        WorkOrder stale = new WorkOrder();
        stale.id = ORDER;
        stale.elevatorId = ELEVATOR;
        stale.status = "PROCESSING";
        stale.regionId = "rg_yubei";
        stale.workerName = "张三";
        stale.workerPlatformId = "pid_zhang";
        stale.assistantName = "配合人A";
        stale.assistantPlatformId = "pid_a";
        stale.assistantSignatureFileId = "file_a_signature";
        stale.assistantSignatureAt = java.time.LocalDateTime.now();
        stale.checklistJson = "[{\"id\":\"it_1\",\"name\":\"曳引机\","
                + "\"isKey\":false,\"photoRequired\":false}]";
        when(orderMapper.selectById(ORDER)).thenReturn(stale);
        when(orderMapper.updateById(any(WorkOrder.class))).thenAnswer(invocation -> {
            WorkOrder saved = invocation.getArgument(0);
            order.assistantName = saved.assistantName;
            order.assistantPlatformId = saved.assistantPlatformId;
            order.assistantSignatureFileId = saved.assistantSignatureFileId;
            order.assistantSignatureAt = saved.assistantSignatureAt;
            return 1;
        });
        org.mockito.Mockito.clearInvocations(orderMapper);

        service.submitItem(ORDER, "it_1", Map.of("result", "NORMAL"), "emp_zhang");

        assertEquals("pid_wang", order.assistantPlatformId);
        assertNull(order.assistantSignatureFileId);
        assertNull(order.assistantSignatureAt);
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<WorkOrder>>
                captor = org.mockito.ArgumentCaptor.forClass(
                        (Class) com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper.class);
        verify(orderMapper).update(any(), captor.capture());
        String sqlSet = captor.getValue().getSqlSet();
        assertTrue(sqlSet.contains("checklist_json"), sqlSet);
        assertFalse(sqlSet.contains("assistant"), sqlSet);
        assertFalse(sqlSet.contains("worker"), sqlSet);
        assertFalse(sqlSet.contains("checkin"), sqlSet);
        assertFalse(sqlSet.contains("signature"), sqlSet);
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
    }

    @Test
    void submitItemConflictsWhenChecklistModifiedConcurrently() {
        order.checklistJson = "[{\"id\":\"it_1\",\"name\":\"曳引机\",\"isKey\":false,\"photoRequired\":false}]";
        when(orderMapper.update(any(), any())).thenReturn(0);

        BizException e = assertThrows(BizException.class,
                () -> service.submitItem(ORDER, "it_1", Map.of("result", "NORMAL"), "emp_zhang"));

        assertEquals(1003, e.getCode());
        assertTrue(e.getMessage().contains("清单已被修改"), e.getMessage());
    }

    @Test
    void runThisTimeConflictsWhenChecklistModifiedConcurrently() {
        order.checklistJson = "[{\"id\":\"it_1\",\"name\":\"曳引机\",\"isKey\":false,\"photoRequired\":false,\"notInThisRun\":true}]";
        when(orderMapper.update(any(), any())).thenReturn(0);

        BizException e = assertThrows(BizException.class,
                () -> service.runThisTime(ORDER, "it_1", "emp_zhang"));

        assertEquals(1003, e.getCode());
        assertTrue(e.getMessage().contains("清单已被修改"), e.getMessage());
    }

    @Test
    void assignPartnerRollsBackWhenAssistantChecksInConcurrently() {
        order.assistantName = "旧配合人";
        order.assistantPlatformId = "pid_old";
        order.assistantSignatureFileId = "file_old_signature";
        when(orderMapper.update(any(), any())).thenReturn(0);

        BizException e = assertThrows(BizException.class,
                () -> service.assignPartner(ORDER, Map.of("employeeId", "emp_wang"), "emp_zhang"));

        assertEquals(1003, e.getCode());
        assertTrue(tx.rolledBack, "条件更新输给并发签到后必须回滚事务");
        assertEquals("pid_old", order.assistantPlatformId);
        assertEquals("file_old_signature", order.assistantSignatureFileId);
        verify(orderMapper, never()).clearAssistantSignature(any());
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
    }

    @Test
    void assistantCheckinNoLongerAccepted() {
        order.assistantName = "王五";
        order.assistantPlatformId = "pid_wang";

        BizException e = assertThrows(BizException.class,
                () -> service.checkin(ORDER, assistantBody(29.61, 106.51), "emp_wang"));

        assertEquals(422, e.getCode(), "配合人指定即自动登记，手动签到不再受理");
        assertTrue(e.getMessage().contains("无需签到"), "提示语：" + e.getMessage());
        assertNull(order.assistantCheckinExtraJson);
        verify(orderMapper, never()).update(any(), any());
    }
}
