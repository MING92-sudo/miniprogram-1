package com.cqwlw.maintenance;

import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.MaintainRecord;
import com.cqwlw.maintenance.entity.WorkOrder;
import com.cqwlw.maintenance.mapper.CompanyMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.HandoverOrderMapper;
import com.cqwlw.maintenance.mapper.InspectRecordMapper;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.mapper.UseUnitMapper;
import com.cqwlw.maintenance.mapper.WorkOrderMapper;
import com.cqwlw.maintenance.mapper.SysParamMapper;
import com.cqwlw.maintenance.service.CheckinThresholdService;
import com.cqwlw.maintenance.service.FileStorageService;
import com.cqwlw.maintenance.service.ChecklistService;
import com.cqwlw.maintenance.service.EmployeeScopeService;
import com.cqwlw.maintenance.service.PlatformReportService;
import com.cqwlw.maintenance.service.WorkOrderService;
import com.cqwlw.maintenance.util.TimeUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WorkOrderWriteScopeTest {

    private static final String GROUP = "维保一班";
    private static final String PID_ZHANG = "pid_zhang";   // 张伟：工单主维保（非本用例登录人）
    private static final String PID_LI = "pid_li";         // 李强：本用例登录人（组员）
    /** 他人工单，已签到但清单未填完：无归属校验时会走业务分支（1003/422）而不是 1403 */
    private static final String FOREIGN_ORDER = "wo_foreign";
    /** 组员工单，待签到：组长可看清单但不可代主维保签到 */
    private static final String GROUP_ORDER = "wo_group";
    /** 本人工单：正向对照，不能被新校验拦掉 */
    private static final String OWN_ORDER = "wo_own";
    private static final String EMP_LI = "emp_li";
    private static final String EMP_CHEN = "emp_chen";
    private static final String CHECKLIST = "[{\"id\":\"it_1\",\"name\":\"曳引机\",\"isKey\":false,\"photoRequired\":false}]";

    private WorkOrderMapper orderMapper;
    private ElevatorMapper elevatorMapper;
    private MaintainRecordMapper recordMapper;
    private PlatformReportService reportService;
    private WorkOrderService service;

    @BeforeEach
    void setUp() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""), WorkOrder.class);
        orderMapper = mock(WorkOrderMapper.class);
        when(orderMapper.update(any(), any())).thenReturn(1);
        recordMapper = mock(MaintainRecordMapper.class);
        reportService = mock(PlatformReportService.class);
        EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
        elevatorMapper = mock(ElevatorMapper.class);
        service = new WorkOrderService(orderMapper, elevatorMapper, mock(UseUnitMapper.class),
                employeeMapper, mock(CompanyMapper.class), recordMapper, mock(FaultMapper.class),
                mock(InspectRecordMapper.class),
                mock(HandoverOrderMapper.class), mock(MessageMapper.class), mock(ChecklistService.class),
                reportService, new EmployeeScopeService(employeeMapper),
                new CheckinThresholdService(mock(SysParamMapper.class), new AppProperties()), mock(FileStorageService.class), TxTestSupport.noopTx(), new AppProperties());

        when(orderMapper.selectById(FOREIGN_ORDER))
                .thenReturn(order(FOREIGN_ORDER, PID_ZHANG, "PROCESSING", TimeUtil.now().minusHours(2)));
        when(orderMapper.selectById(GROUP_ORDER)).thenReturn(order(GROUP_ORDER, PID_ZHANG, "PENDING", null));
        when(orderMapper.selectById(OWN_ORDER)).thenReturn(order(OWN_ORDER, PID_LI, "PENDING", null));
        when(employeeMapper.selectById(EMP_LI)).thenReturn(employee(EMP_LI, "李强", "MAINT_TECH", PID_LI));
        when(employeeMapper.selectById(EMP_CHEN)).thenReturn(employee(EMP_CHEN, "陈刚", "LEADER", "pid_chen"));
        when(employeeMapper.selectById("emp_admin")).thenReturn(employee("emp_admin", "管理员", "PLATFORM_ADMIN", "pid_admin"));
        when(employeeMapper.selectById("emp_nopid")).thenReturn(employee("emp_nopid", "无平台", "MAINT_TECH", null));
        // 组长按班组展开：本组 = 张伟 + 李强（EmployeeScopeService.sameGroup 走 selectList）
        when(employeeMapper.selectList(any())).thenReturn(List.of(
                employee("emp_zhang", "张伟", "MAINT_TECH", PID_ZHANG),
                employee(EMP_LI, "李强", "MAINT_TECH", PID_LI)));
    }

    @Test
    void workerCannotCheckinForeignOrder() {
        assertForbidden(() -> service.checkin(FOREIGN_ORDER, Map.of("role", "PRINCIPAL"), EMP_LI));
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
    }

    @Test
    void workerCannotReadForeignChecklist() {
        assertForbidden(() -> service.getChecklist(FOREIGN_ORDER, EMP_LI));
    }

    @Test
    void workerCannotSubmitForeignChecklistItem() {
        assertForbidden(() -> service.submitItem(FOREIGN_ORDER, "it_1", Map.of("result", "NORMAL"), EMP_LI));
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
    }

    @Test
    void workerCannotRunThisTimeOnForeignOrder() {
        assertForbidden(() -> service.runThisTime(FOREIGN_ORDER, "it_1", EMP_LI));
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
    }

    /** 签退是 2.6 上报入口：越权必须拦在业务校验之前，且不留本地记录、不触发上报 */
    @Test
    void workerCannotCheckoutForeignOrder() {
        assertForbidden(() -> service.checkout(FOREIGN_ORDER, Map.of(), EMP_LI));
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
        verify(recordMapper, never()).insert(any(MaintainRecord.class));
        verify(reportService, never()).attemptUpload(any());
    }

    /** B4：管理员也不得代主维保签退（代签退会用员工签名向监管平台写数据）。 */
    @Test
    void platformAdminCannotCheckoutOthersOrder() {
        assertForbidden(() -> service.checkout(OWN_ORDER, Map.of(), "emp_admin"));
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
        verify(recordMapper, never()).insert(any(MaintainRecord.class));
        verify(reportService, never()).attemptUpload(any());
    }

    /** 无平台人员 ID 的普通员工签到应返回 422（文档口径），而不是归属 1403。 */
    @Test
    void workerWithoutPlatformIdGets422OnCheckin() {
        BizException e = assertThrows(BizException.class, () -> service.checkin(OWN_ORDER,
                Map.of("role", "PRINCIPAL", "latitude", "29.6", "longitude", "106.5"), "emp_nopid"));
        assertEquals(422, e.getCode());
    }

    /** resolve-by-elevator 同样须过归属校验——凭电梯编码不得读取他班组工单全量信息 */
    @Test
    void workerCannotResolveForeignOrderByElevatorCode() {
        com.cqwlw.maintenance.entity.Elevator el = new com.cqwlw.maintenance.entity.Elevator();
        el.id = "el_1";
        when(elevatorMapper.selectOne(any())).thenReturn(el);
        when(orderMapper.selectList(any())).thenReturn(List.of(
                order(FOREIGN_ORDER, PID_ZHANG, "PROCESSING", TimeUtil.now().minusHours(2))));
        assertForbidden(() -> service.resolveByElevator("code_x", EMP_LI));
    }

    @Test
    void itemValueAcceptsNumericStringButRejectsGarbage() {
        Map<String, Object> ok = new java.util.HashMap<>();
        ok.put("result", "NORMAL");
        ok.put("value", "12.5");
        service.submitItem(OWN_ORDER, "it_1", ok, EMP_LI);
        assertTrue(orderMapper.selectById(OWN_ORDER).checklistJson.contains("12.5"),
                "字符串数值应被解析落库");
        verify(orderMapper).update(any(), any());

        Map<String, Object> bad = new java.util.HashMap<>();
        bad.put("result", "NORMAL");
        bad.put("value", "abc");
        BizException e = assertThrows(BizException.class,
                () -> service.submitItem(OWN_ORDER, "it_1", bad, EMP_LI));
        assertEquals(422, e.getCode());
    }

    @Test
    void workerCanOperateOwnOrder() {
        Map<String, Object> result = service.checkin(OWN_ORDER,
                Map.of("role", "PRINCIPAL", "latitude", "29.6000", "longitude", "106.5000"), EMP_LI);
        assertNotNull(result.get("checkinId"));
        assertNotNull(service.getChecklist(OWN_ORDER, EMP_LI).get("items"));
    }

    @Test
    void groupLeaderCanReadChecklistButCannotCheckinForMember() {
        when(orderMapper.selectById(GROUP_ORDER)).thenReturn(order(GROUP_ORDER, null, "PENDING", null));
        assertForbidden(() -> service.checkin(GROUP_ORDER,
                Map.of("role", "PRINCIPAL", "latitude", "29.6000", "longitude", "106.5000"), EMP_CHEN));
        verify(orderMapper, never()).updateById(any(WorkOrder.class));
        assertEquals(1, ((List<?>) service.getChecklist(GROUP_ORDER, EMP_CHEN).get("items")).size());
    }

    private void assertForbidden(Runnable call) {
        BizException e = assertThrows(BizException.class, call::run);
        assertEquals(1403, e.getCode(), "越权作业应返回 1403（仅可查看或操作本人工单或本班组工单）");
    }

    private static WorkOrder order(String id, String workerPlatformId, String status, LocalDateTime checkinTime) {
        WorkOrder o = new WorkOrder();
        o.id = id;
        o.orderNo = "WO-" + id;
        o.elevatorId = "el_1";
        o.workType = "半月维保";
        o.workTypeCode = "HM";
        o.status = status;
        o.workerName = "张伟";
        o.workerPlatformId = workerPlatformId;
        o.assistantName = "";
        o.assistantPlatformId = "";
        o.checkinTime = checkinTime;
        o.checklistJson = CHECKLIST;
        return o;
    }

    private static Employee employee(String id, String name, String role, String platformId) {
        Employee e = new Employee();
        e.id = id;
        e.name = name;
        e.role = role;
        e.platformId = platformId;
        e.groupName = GROUP;
        return e;
    }
}
