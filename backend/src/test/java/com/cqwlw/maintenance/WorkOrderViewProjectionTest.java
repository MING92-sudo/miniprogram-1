package com.cqwlw.maintenance;

import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.SysParam;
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

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkOrderViewProjectionTest {

    private SysParamMapper paramMapper;
    private AppProperties props;
    private WorkOrderService service;

    @BeforeEach
    void setUp() {
        paramMapper = mock(SysParamMapper.class);
        props = new AppProperties();
        props.setJwtSecret("unit-test-secret-key-0123456789-abcdefghijk");
        props.setCheckinThresholdMeters(200);
        service = new WorkOrderService(mock(WorkOrderMapper.class), mock(ElevatorMapper.class),
                mock(UseUnitMapper.class), mock(EmployeeMapper.class), mock(CompanyMapper.class),
                mock(MaintainRecordMapper.class), mock(FaultMapper.class), mock(InspectRecordMapper.class),
                mock(HandoverOrderMapper.class), mock(MessageMapper.class), mock(ChecklistService.class),
                mock(PlatformReportService.class), mock(EmployeeScopeService.class),
                new CheckinThresholdService(paramMapper, props), mock(FileStorageService.class),
                TxTestSupport.noopTx(), props);
    }

    private static SysParam param(String key, String value) {
        SysParam p = new SysParam();
        p.paramKey = key;
        p.paramValue = value;
        return p;
    }

    private static Elevator elevator(Integer threshold, String category) {
        Elevator el = new Elevator();
        el.id = "el_1";
        el.checkinThreshold = threshold;
        el.category = category;
        return el;
    }

    private static WorkOrder order() {
        WorkOrder o = new WorkOrder();
        o.id = "wo_1";
        o.orderNo = "WO-1";
        o.elevatorId = "el_1";
        o.status = "PENDING";
        return o;
    }

    @Test
    void elevatorViewUsesResolvedThresholdWhenElevatorLevelAbsent() {
        when(paramMapper.selectById("checkin.threshold.category.液压驱动电梯"))
                .thenReturn(param("k", "300"));

        assertEquals(300, service.elevatorView(elevator(null, "液压驱动电梯")).get("checkinThreshold"),
                "电梯无值时按品种级返回实际阈值，而非仅回退 200 的隐含假设");
    }

    @Test
    void elevatorViewKeepsElevatorLevelThreshold() {
        assertEquals(50, service.elevatorView(elevator(50, "液压驱动电梯")).get("checkinThreshold"));
    }

    @Test
    void toMapIncludesServerNow() {
        Object serverNow = service.toMap(order(), false).get("serverNow");
        assertNotNull(serverNow);
        assertTrue(String.valueOf(serverNow).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"),
                "serverNow 应为 yyyy-MM-dd HH:mm:ss 服务端时钟");
    }

    @Test
    void toMapProjectsDuoRequiredAndClaimedViaPool() {
        WorkOrder o = order();
        o.duoRequired = Boolean.TRUE;
        o.checkinExtraJson = "{\"role\":\"PRINCIPAL\",\"claimedViaPool\":true}";

        Map<String, Object> m = service.toMap(o, false);

        assertEquals(Boolean.TRUE, m.get("duoRequired"));
        assertEquals(Boolean.TRUE, m.get("claimedViaPool"));
    }

    @Test
    void toMapClaimedViaPoolFalseWithoutFlag() {
        Map<String, Object> m = service.toMap(order(), false);
        assertEquals(Boolean.FALSE, m.get("duoRequired"));
        assertEquals(Boolean.FALSE, m.get("claimedViaPool"));
    }
}
