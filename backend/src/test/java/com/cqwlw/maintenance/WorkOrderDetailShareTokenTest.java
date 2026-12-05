package com.cqwlw.maintenance;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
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
import com.cqwlw.maintenance.mapper.SysParamMapper;
import com.cqwlw.maintenance.mapper.UseUnitMapper;
import com.cqwlw.maintenance.mapper.WorkOrderMapper;
import com.cqwlw.maintenance.service.CheckinThresholdService;
import com.cqwlw.maintenance.service.ChecklistService;
import com.cqwlw.maintenance.service.EmployeeScopeService;
import com.cqwlw.maintenance.service.FileStorageService;
import com.cqwlw.maintenance.service.PlatformReportService;
import com.cqwlw.maintenance.service.WorkOrderService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 工单详情投影的匿名签署令牌隔离：shareToken/signUrl 仅主/配合人本人可见，同班组读者剔除（同 RecordController.isAssignee）。 */
class WorkOrderDetailShareTokenTest {

    private static final String ORDER = "wo_detail";
    private static final String PID_WORKER = "P_W";
    private static final String PID_ASSISTANT = "P_A";
    private static final String PID_LEADER = "P_L";
    private static final String WORKER_ID = "emp_w";
    private static final String LEADER_ID = "emp_l";

    private WorkOrderMapper orderMapper;
    private ElevatorMapper elevatorMapper;
    private MaintainRecordMapper recordMapper;
    private EmployeeMapper employeeMapper;
    private WorkOrderService service;
    private MaintainRecord rec;

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), MaintainRecord.class);
    }

    @BeforeEach
    void setUp() {
        orderMapper = mock(WorkOrderMapper.class);
        elevatorMapper = mock(ElevatorMapper.class);
        recordMapper = mock(MaintainRecordMapper.class);
        employeeMapper = mock(EmployeeMapper.class);
        AppProperties props = new AppProperties();
        props.setPublicBaseUrl("https://app.example.com");
        service = new WorkOrderService(orderMapper, elevatorMapper, mock(UseUnitMapper.class),
                employeeMapper, mock(CompanyMapper.class), recordMapper, mock(FaultMapper.class),
                mock(InspectRecordMapper.class), mock(HandoverOrderMapper.class), mock(MessageMapper.class),
                mock(ChecklistService.class), mock(PlatformReportService.class),
                new EmployeeScopeService(employeeMapper),
                new CheckinThresholdService(mock(SysParamMapper.class), new AppProperties()),
                mock(FileStorageService.class), TxTestSupport.noopTx(), props);

        WorkOrder o = new WorkOrder();
        o.id = ORDER;
        o.orderNo = "WB20261206001";
        o.elevatorId = "el_1";
        o.status = "DONE";
        o.workType = "半月保";
        o.workTypeCode = "HM";
        o.workerName = "张伟";
        o.workerPlatformId = PID_WORKER;
        o.assistantName = "李强";
        o.assistantPlatformId = PID_ASSISTANT;
        o.checkinTime = LocalDateTime.of(2026, 12, 6, 9, 0);
        o.checkoutTime = LocalDateTime.of(2026, 12, 6, 9, 40);
        o.originalRecordId = "rec_orig_1";
        o.checklistJson = "[]";
        when(orderMapper.selectById(ORDER)).thenReturn(o);
        when(elevatorMapper.selectById(any())).thenReturn(null);

        rec = new MaintainRecord();
        rec.id = "ur_1";
        rec.shareToken = "sg-secret";
        rec.reportStatus = "SUBMITTED";
        rec.lifecycleStatus = "PENDING_CLIENT_SIGNATURE";
        rec.confirmStatus = "PENDING";
        rec.version = 1;
        rec.workerPlatformId = PID_WORKER;
        rec.assistantPlatformId = PID_ASSISTANT;
        when(recordMapper.selectOne(any())).thenReturn(rec);

        when(employeeMapper.selectById(WORKER_ID)).thenReturn(employee(WORKER_ID, "张伟", "MAINT_TECH", PID_WORKER));
        when(employeeMapper.selectById(LEADER_ID)).thenReturn(employee(LEADER_ID, "陈刚", "LEADER", PID_LEADER));
        when(employeeMapper.selectList(any())).thenReturn(List.of(
                employee(WORKER_ID, "张伟", "MAINT_TECH", PID_WORKER),
                employee(LEADER_ID, "陈刚", "LEADER", PID_LEADER)));
    }

    @Test
    @SuppressWarnings("unchecked")
    void nonAssigneeGroupReaderGetsRecordInfoWithoutShareToken() {
        Map<String, Object> view = service.getOrderView(ORDER, LEADER_ID);
        Map<String, Object> info = (Map<String, Object>) view.get("recordInfo");
        assertNotNull(info, "同班组读者仍可见记录内部投影，但不得含匿名签署令牌");
        assertEquals("ur_1", info.get("id"));
        assertFalse(info.containsKey("shareToken"), "非主/配合人不得拿到 shareToken");
        assertFalse(info.containsKey("signUrl"), "非主/配合人不得拿到 signUrl");
    }

    @Test
    @SuppressWarnings("unchecked")
    void assigneeKeepsShareTokenAndSignUrl() {
        Map<String, Object> view = service.getOrderView(ORDER, WORKER_ID);
        Map<String, Object> info = (Map<String, Object>) view.get("recordInfo");
        assertNotNull(info);
        assertEquals("sg-secret", info.get("shareToken"), "主维保本人保留 shareToken（复制签署链接依赖）");
        String signUrl = (String) info.get("signUrl");
        assertNotNull(signUrl, "主维保本人保留 signUrl");
        assertEquals(true, signUrl.contains("sg-secret"));
    }

    /** 记录签署人与工单当前主/配合人不一致（返修换人）时，当前主维保不得再取签署令牌。 */
    @Test
    @SuppressWarnings("unchecked")
    void recordSignerMismatchWithCurrentOrderAssigneesHidesShareToken() {
        rec.workerPlatformId = "P_OLD_W";
        rec.assistantPlatformId = "P_OLD_A";
        Map<String, Object> view = service.getOrderView(ORDER, WORKER_ID);
        Map<String, Object> info = (Map<String, Object>) view.get("recordInfo");
        assertNotNull(info);
        assertFalse(info.containsKey("shareToken"), "记录签署人非当前主维保，不得暴露 shareToken");
        assertFalse(info.containsKey("signUrl"), "记录签署人非当前主维保，不得暴露 signUrl");
    }

    /** recordInfo 取同一 originalRecordId 下最新版本：版本倒序 + 创建时间倒序，返修后不返回 v1。 */
    @Test
    void recordInfoQueryOrdersByVersionThenCreatedAtDesc() {
        service.getOrderView(ORDER, WORKER_ID);

        ArgumentCaptor<LambdaQueryWrapper<MaintainRecord>> captor =
                ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(recordMapper).selectOne(captor.capture());
        String orderBy = captor.getValue().getExpression().getOrderBy().getSqlSegment();
        String upper = orderBy.toUpperCase();
        assertTrue(upper.contains("VERSION"), orderBy);
        assertTrue(upper.contains("CREATED_AT"), orderBy);
        assertTrue(upper.contains("DESC"), orderBy);
        assertTrue(upper.indexOf("VERSION") < upper.indexOf("CREATED_AT"), orderBy);
    }

    private static Employee employee(String id, String name, String role, String platformId) {
        Employee e = new Employee();
        e.id = id;
        e.name = name;
        e.role = role;
        e.platformId = platformId;
        e.groupName = "维保一班";
        return e;
    }
}
