package com.cqwlw.maintenance;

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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 签到（键缺失裸跑路径）事务边界：认领/改单/回填同成同败，末写失败时整体回滚。 */
class CheckinTransactionTest {

    private static final String ORDER = "wo_claim";
    private static final String ELEVATOR = "el_claim";
    private static final String EMP = "emp_zhang";

    private WorkOrderMapper orderMapper;
    private ElevatorMapper elevatorMapper;
    private EmployeeMapper employeeMapper;

    @BeforeEach
    void setUp() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""), WorkOrder.class);
        orderMapper = mock(WorkOrderMapper.class);
        when(orderMapper.update(any(), any())).thenReturn(1);
        elevatorMapper = mock(ElevatorMapper.class);
        employeeMapper = mock(EmployeeMapper.class);
    }

    private static Map<String, Object> body() {
        Map<String, Object> b = new HashMap<>();
        b.put("role", "PRINCIPAL");
        b.put("latitude", "29.6");
        b.put("longitude", "106.5");
        return b;
    }

    @Test
    void checkinRollsBackWhenBackfillFails() {
        WorkOrder order = new WorkOrder();
        order.id = ORDER;
        order.elevatorId = ELEVATOR;
        order.status = "PENDING";
        order.regionId = "rg_yubei";
        when(orderMapper.selectById(ORDER)).thenReturn(order);
        when(orderMapper.claimOrder(ORDER, "张三", "pid_zhang")).thenReturn(1);

        Elevator elevator = new Elevator();
        elevator.id = ELEVATOR;
        when(elevatorMapper.selectById(ELEVATOR)).thenReturn(elevator);
        when(elevatorMapper.backfillGeoIfMissing(any(), any(), any()))
                .thenThrow(new IllegalStateException("injected backfill failure"));

        Employee worker = new Employee();
        worker.id = EMP;
        worker.name = "张三";
        worker.role = "MAINT_TECH";
        worker.platformId = "pid_zhang";
        when(employeeMapper.selectById(EMP)).thenReturn(worker);

        AppProperties props = new AppProperties();
        props.setJwtSecret("unit-test-secret-key-0123456789-abcdefghijk");
        WorkOrderService raw = new WorkOrderService(orderMapper, elevatorMapper, mock(UseUnitMapper.class),
                employeeMapper, mock(CompanyMapper.class), mock(MaintainRecordMapper.class),
                mock(FaultMapper.class), mock(InspectRecordMapper.class), mock(HandoverOrderMapper.class),
                mock(MessageMapper.class), mock(ChecklistService.class), mock(PlatformReportService.class),
                new EmployeeScopeService(employeeMapper),
                new CheckinThresholdService(mock(SysParamMapper.class), props),
                mock(FileStorageService.class), TxTestSupport.noopTx(), props);

        TxTestSupport.TxProbe probe = new TxTestSupport.TxProbe();
        WorkOrderService service = TxTestSupport.transactionalProxy(raw, probe);

        assertThrows(IllegalStateException.class, () -> service.checkin(ORDER, body(), EMP));

        verify(orderMapper).claimOrder(ORDER, "张三", "pid_zhang");
        verify(orderMapper).update(any(), any());
        assertTrue(probe.rolledBack.get(), "末写失败必须回滚认领与改单");
        assertFalse(probe.committed.get(), "末写失败不得提交");
    }
}
