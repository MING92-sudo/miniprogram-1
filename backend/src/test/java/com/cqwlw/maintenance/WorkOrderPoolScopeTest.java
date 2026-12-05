package com.cqwlw.maintenance;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.config.AppProperties;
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
import com.cqwlw.maintenance.service.EmployeeRegionService;
import com.cqwlw.maintenance.service.EmployeeScopeService;
import com.cqwlw.maintenance.service.FileStorageService;
import com.cqwlw.maintenance.service.PlatformReportService;
import com.cqwlw.maintenance.service.WorkOrderService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 区域抢单池可见性与归属谓词：未认领工单——登录人持平台ID 且（工单无区域，或登录人无区域=不限区域，或工单 regionId == 登录人 regionId）即可见/可操作。 */
class WorkOrderPoolScopeTest {

    private static final String R1 = "region_yubei";
    private static final String R2 = "region_jiangbei";
    private static final String PID_W1 = "pid_w1";
    private static final String PID_PEER = "pid_peer";
    private static final String PID_W2 = "pid_w2";
    private static final String PID_NOREGION = "pid_noregion";

    private static final String EMP_W1 = "emp_w1";             // 张伟：R1 持平台ID
    private static final String EMP_PEER = "emp_peer";         // 同区域同事：R1 持平台ID
    private static final String EMP_W2 = "emp_w2";             // 李强：R2 持平台ID
    private static final String EMP_NOPID = "emp_nopid";       // 王五：R1 但无平台ID
    private static final String EMP_NOREGION = "emp_noregion"; // 赵六：无区域但持平台ID
    private static final String EMP_ADMIN = "emp_admin";       // 管理角色：全可见

    private WorkOrderMapper orderMapper;
    private EmployeeMapper employeeMapper;
    private WorkOrderService service;

    @BeforeAll
    static void initMybatisPlusLambdaCache() {
        // 纯 Mockito 单测无 MyBatis 环境，getSqlSegment() 需 TableInfo 缓存
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkOrder.class);
    }

    @BeforeEach
    void setUp() {
        orderMapper = mock(WorkOrderMapper.class);
        employeeMapper = mock(EmployeeMapper.class);
        service = serviceWith(new AppProperties());

        when(employeeMapper.selectById(EMP_W1)).thenReturn(employee(EMP_W1, "MAINT_TECH", R1, PID_W1));
        when(employeeMapper.selectById(EMP_PEER)).thenReturn(employee(EMP_PEER, "MAINT_TECH", R1, PID_PEER));
        when(employeeMapper.selectById(EMP_W2)).thenReturn(employee(EMP_W2, "MAINT_TECH", R2, PID_W2));
        when(employeeMapper.selectById(EMP_NOPID)).thenReturn(employee(EMP_NOPID, "MAINT_TECH", R1, null));
        when(employeeMapper.selectById(EMP_NOREGION)).thenReturn(employee(EMP_NOREGION, "MAINT_TECH", null, PID_NOREGION));
        when(employeeMapper.selectById(EMP_ADMIN)).thenReturn(employee(EMP_ADMIN, "PLATFORM_ADMIN", null, null));
        // 区域成员展开（visibleReadPlatformIds 用）：内容不影响池分支断言，给同区两人即可
        when(employeeMapper.selectList(any())).thenReturn(List.of(
                employee(EMP_W1, "MAINT_TECH", R1, PID_W1),
                employee(EMP_PEER, "MAINT_TECH", R1, PID_PEER)));
    }

    private WorkOrderService serviceWith(AppProperties props) {
        return new WorkOrderService(orderMapper, mock(ElevatorMapper.class), mock(UseUnitMapper.class),
                employeeMapper, mock(CompanyMapper.class), mock(MaintainRecordMapper.class),
                mock(FaultMapper.class), mock(InspectRecordMapper.class),
                mock(HandoverOrderMapper.class), mock(MessageMapper.class), mock(ChecklistService.class),
                mock(PlatformReportService.class), new EmployeeScopeService(employeeMapper),
                new CheckinThresholdService(mock(SysParamMapper.class), new AppProperties()),
                mock(FileStorageService.class), TxTestSupport.noopTx(), props);
    }

    /** 池象限①：同区域 + 持平台ID → 未认领工单可见且可过归属校验 */
    @Test
    void unclaimedOrderVisibleToSameRegionWorkerWithPlatformId() {
        WorkOrder o = poolOrder("wo_pool_r1", R1);
        assertEquals(1, service.scopeOrders(List.of(o), EMP_W1).size());
        assertDoesNotThrow(() -> service.requireOrderScope(o, EMP_W1));
    }

    /** 池象限②：持平台ID但区域不同 → 不可见、1403 */
    @Test
    void unclaimedOrderInvisibleToOtherRegion() {
        WorkOrder o = poolOrder("wo_pool_r1", R1);
        assertTrue(service.scopeOrders(List.of(o), EMP_W2).isEmpty());
        BizException e = assertThrows(BizException.class, () -> service.requireOrderScope(o, EMP_W2));
        assertEquals(1403, e.getCode());
    }

    @Test
    void unclaimedOrderInvisibleToWorkerWithoutPlatformId() {
        WorkOrder o = poolOrder("wo_pool_r1", R1);
        assertTrue(service.scopeOrders(List.of(o), EMP_NOPID).isEmpty());
        BizException e = assertThrows(BizException.class, () -> service.requireOrderScope(o, EMP_NOPID));
        assertEquals(1403, e.getCode());
    }

    @Test
    void noRegionOrderVisibleToAnyPlatformIdHolder() {
        WorkOrder o = poolOrder("wo_pool_free", null);
        assertEquals(1, service.scopeOrders(List.of(o), EMP_NOREGION).size());
        assertDoesNotThrow(() -> service.requireOrderScope(o, EMP_NOREGION));
        assertEquals(1, service.scopeOrders(List.of(o), EMP_W1).size());
        // 无平台ID 员工即使面对不限区域工单也不可见
        assertTrue(service.scopeOrders(List.of(o), EMP_NOPID).isEmpty());
    }

    /** 认领回收：工单被同区域同事认领后，其他池成员不可操作（1403）；管理角色仍全可见 */
    @Test
    void claimedOrderInvisibleToOtherPoolMembers() {
        WorkOrder claimed = claimedOrder("wo_claimed", R1, PID_W1);
        BizException e = assertThrows(BizException.class, () -> service.requireOrderScope(claimed, EMP_PEER));
        assertEquals(1403, e.getCode());
        // 认领人本人不受影响
        assertDoesNotThrow(() -> service.requireOrderScope(claimed, EMP_W1));
        // 管理角色（ids==null）全可见语义不变
        assertDoesNotThrow(() -> service.requireOrderScope(claimed, EMP_ADMIN));
        assertEquals(1, service.scopeOrders(List.of(claimed), EMP_ADMIN).size());
    }

    /** 不限区域：员工 regionId 为空时可认领任意区域的池工单 */
    @Test
    void unlimitedRegionWorkerSeesAndClaimsRegionalPoolOrders() {
        WorkOrder r1 = poolOrder("wo_pool_r1", R1);
        WorkOrder r2 = poolOrder("wo_pool_r2", R2);
        assertEquals(2, service.scopeOrders(List.of(r1, r2), EMP_NOREGION).size());
        assertDoesNotThrow(() -> service.requireOrderScope(r1, EMP_NOREGION));
        assertDoesNotThrow(() -> service.requireOrderScope(r2, EMP_NOREGION));
    }

    /** 强校验开关只约束电梯/工单区域；员工不限区域仍可认领已分区工单，无区域工单仍不进池 */
    @Test
    void regionRequiredModeStillLetsUnlimitedWorkerClaimRegionalOrders() {
        AppProperties props = new AppProperties();
        props.setRegionRequired(true);
        WorkOrderService strict = serviceWith(props);

        WorkOrder regional = poolOrder("wo_strict_r1", R1);
        WorkOrder unregional = poolOrder("wo_strict_free", null);
        assertEquals(1, strict.scopeOrders(List.of(regional, unregional), EMP_NOREGION).size());
        assertDoesNotThrow(() -> strict.requireOrderScope(regional, EMP_NOREGION));
        assertTrue(strict.scopeOrders(List.of(unregional), EMP_NOREGION).isEmpty());
    }

    /** 列表查询：不限区域员工不得附加 region_id 限制，否则列表看不到其他区域工单 */
    @Test
    void listQueryForUnlimitedRegionWorkerHasNoRegionRestriction() {
        Page<WorkOrder> empty = new Page<>(1, 20);
        when(orderMapper.selectPage(any(), any())).thenReturn(empty);

        service.listOrders(Map.of(), EMP_NOREGION);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<WorkOrder>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(orderMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertFalse(sql.contains("region_id"), "不限区域员工列表查询不应限制 region_id：" + sql);
    }

    /** 列表查询：绑定区域的员工仍只看本区域池工单 */
    @Test
    void listQueryForRegionBoundWorkerStillRestrictsToOwnRegion() {
        Page<WorkOrder> empty = new Page<>(1, 20);
        when(orderMapper.selectPage(any(), any())).thenReturn(empty);

        service.listOrders(Map.of(), EMP_W1);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<WorkOrder>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(orderMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("region_id"), "绑定区域员工的列表查询必须带 region_id 谓词：" + sql);
    }

    /** 多区域：每个关联区域的池工单都可认领，未关联区域仍 1403 */
    @Test
    void multiRegionWorkerClaimsPoolOrdersInEveryAssignedRegion() {
        Employee me = employee(EMP_NOREGION, "MAINT_TECH", null, PID_NOREGION);
        me.regionIds = List.of(R1, R2);
        when(employeeMapper.selectById(EMP_NOREGION)).thenReturn(me);
        WorkOrder r1 = poolOrder("wo_multi_r1", R1);
        WorkOrder r2 = poolOrder("wo_multi_r2", R2);
        WorkOrder other = poolOrder("wo_multi_other", "region_other");

        assertEquals(2, service.scopeOrders(List.of(r1, r2, other), EMP_NOREGION).size());
        assertDoesNotThrow(() -> service.requireOrderScope(r1, EMP_NOREGION));
        assertDoesNotThrow(() -> service.requireOrderScope(r2, EMP_NOREGION));
        BizException e = assertThrows(BizException.class,
                () -> service.requireOrderScope(other, EMP_NOREGION));
        assertEquals(1403, e.getCode());
    }

    /** 多区域列表查询必须用 IN，而不是旧单值等值 */
    @Test
    void multiRegionListQueryUsesInPredicate() {
        Employee me = employee(EMP_NOREGION, "MAINT_TECH", null, PID_NOREGION);
        me.regionIds = List.of(R1, R2);
        when(employeeMapper.selectById(EMP_NOREGION)).thenReturn(me);
        Page<WorkOrder> empty = new Page<>(1, 20);
        when(orderMapper.selectPage(any(), any())).thenReturn(empty);

        service.listOrders(Map.of(), EMP_NOREGION);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaQueryWrapper<WorkOrder>> captor = ArgumentCaptor.forClass(LambdaQueryWrapper.class);
        verify(orderMapper).selectPage(any(), captor.capture());
        String sql = captor.getValue().getSqlSegment().toLowerCase();
        assertTrue(sql.contains("region_id in"), sql);
        Collection<Object> params = captor.getValue().getParamNameValuePairs().values();
        assertTrue(params.contains(R1), "IN 参数应包含 R1：" + params);
        assertTrue(params.contains(R2), "IN 参数应包含 R2：" + params);
    }

    /** 配合人候选：多区域员工任一关联区域匹配即可，完全不相交仍排除 */
    @Test
    void partnerCandidatesAllowAnyAssignedRegion() {
        WorkOrder o = claimedOrder("wo_partner_multi", R1, PID_W1);
        when(orderMapper.selectById(o.id)).thenReturn(o);
        Employee peerBoth = employee(EMP_PEER, "MAINT_TECH", R2, PID_PEER);
        peerBoth.regionIds = List.of(R2, R1);
        Employee otherOnly = employee(EMP_W2, "MAINT_TECH", R2, PID_W2);
        otherOnly.regionIds = List.of(R2);
        when(employeeMapper.selectList(isNull())).thenReturn(List.of(
                employee(EMP_W1, "MAINT_TECH", R1, PID_W1), peerBoth, otherOnly,
                employee(EMP_NOREGION, "MAINT_TECH", null, PID_NOREGION)));

        Map<String, Object> out = service.partnerCandidates(o.id, EMP_W1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) out.get("list");
        java.util.Set<String> ids = list.stream().map(m -> String.valueOf(m.get("id")))
                .collect(java.util.stream.Collectors.toSet());

        assertTrue(ids.contains(EMP_PEER), "任一关联区域命中即可指定");
        assertTrue(ids.contains(EMP_NOREGION), "不限区域员工可指定");
        assertFalse(ids.contains(EMP_W2), "区域不相交不可指定");
    }

    /** 配合人候选必须走生产 hydrate 路径：旧列第一区域之外的关联区域也要命中 */
    @Test
    void partnerCandidatesHydrateMultiRegionCandidates() {
        WorkOrder o = claimedOrder("wo_partner_hydrate", R1, PID_W1);
        when(orderMapper.selectById(o.id)).thenReturn(o);
        Employee peer = employee(EMP_PEER, "MAINT_TECH", R2, PID_PEER); // 旧列只存 R2
        when(employeeMapper.selectList(isNull())).thenReturn(List.of(
                employee(EMP_W1, "MAINT_TECH", R1, PID_W1),
                peer,
                employee(EMP_NOREGION, "MAINT_TECH", null, PID_NOREGION)));
        EmployeeRegionService regions = mock(EmployeeRegionService.class);
        doAnswer(inv -> {
            for (Employee e : (List<Employee>) inv.getArgument(0)) {
                if (EMP_PEER.equals(e.id)) {
                    e.regionIds = List.of(R2, R1);
                } else if (EMP_NOREGION.equals(e.id)) {
                    e.regionIds = List.of();
                } else {
                    e.regionIds = List.of(R1);
                }
            }
            return null;
        }).when(regions).hydrateAll(any());
        service.setEmployeeRegionService(regions);

        List<Map<String, Object>> list = (List<Map<String, Object>>) service.partnerCandidates(o.id, EMP_W1).get("list");
        java.util.Set<String> ids = list.stream().map(m -> String.valueOf(m.get("id")))
                .collect(java.util.stream.Collectors.toSet());

        assertTrue(ids.contains(EMP_PEER), "第二关联区域命中应可指定");
    }

    /** 指定配合人同样要 hydrate 候选人区域 */
    @Test
    void assignPartnerHydratesCandidateRegions() {
        WorkOrder o = claimedOrder("wo_partner_assign", R1, PID_W1);
        when(orderMapper.selectById(o.id)).thenReturn(o);
        Employee peer = employee(EMP_PEER, "MAINT_TECH", R2, PID_PEER);
        when(employeeMapper.selectById(EMP_PEER)).thenReturn(peer);
        EmployeeRegionService regions = mock(EmployeeRegionService.class);
        doAnswer(inv -> {
            ((Employee) inv.getArgument(0)).regionIds = List.of(R2, R1);
            return null;
        }).when(regions).hydrate(any());
        service.setEmployeeRegionService(regions);
        when(orderMapper.update(any(), any())).thenReturn(1);

        Map<String, Object> out = service.assignPartner(o.id, Map.of("employeeId", EMP_PEER), EMP_W1);

        assertEquals(true, out.get("ok"));
        assertEquals(EMP_PEER, out.get("assistantName"));
    }

    /** 配合人候选：不限区域员工可被任意区域工单指定，异区域仍排除 */
    @Test
    void partnerCandidatesIncludeUnlimitedRegionWorker() {
        WorkOrder o = claimedOrder("wo_partner", R1, PID_W1);
        when(orderMapper.selectById(o.id)).thenReturn(o);
        when(employeeMapper.selectList(isNull())).thenReturn(List.of(
                employee(EMP_W1, "MAINT_TECH", R1, PID_W1),
                employee(EMP_PEER, "MAINT_TECH", R1, PID_PEER),
                employee(EMP_W2, "MAINT_TECH", R2, PID_W2),
                employee(EMP_NOREGION, "MAINT_TECH", null, PID_NOREGION)));

        Map<String, Object> out = service.partnerCandidates(o.id, EMP_W1);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) out.get("list");
        java.util.Set<String> ids = list.stream().map(m -> String.valueOf(m.get("id")))
                .collect(java.util.stream.Collectors.toSet());
        assertTrue(ids.contains(EMP_PEER), "同区域同事应可指定");
        assertTrue(ids.contains(EMP_NOREGION), "不限区域员工应可指定");
        assertFalse(ids.contains(EMP_W2), "异区域员工不可指定");
        assertFalse(ids.contains(EMP_W1), "主维保本人不可指定为配合人");
    }

    private static WorkOrder poolOrder(String id, String regionId) {
        WorkOrder o = new WorkOrder();
        o.id = id;
        o.orderNo = "WO-" + id;
        o.elevatorId = "el_1";
        o.workType = "半月维保";
        o.workTypeCode = "HM";
        o.status = "PENDING";
        o.workerName = null;
        o.workerPlatformId = null;
        o.assistantName = null;
        o.assistantPlatformId = null;
        o.regionId = regionId;
        return o;
    }

    private static WorkOrder claimedOrder(String id, String regionId, String workerPlatformId) {
        WorkOrder o = poolOrder(id, regionId);
        o.status = "PROCESSING";
        o.workerName = "张伟";
        o.workerPlatformId = workerPlatformId;
        return o;
    }

    private static Employee employee(String id, String role, String regionId, String platformId) {
        Employee e = new Employee();
        e.id = id;
        e.name = id;
        e.role = role;
        e.regionId = regionId;
        e.platformId = platformId;
        e.groupName = "维保一班";
        return e;
    }
}
