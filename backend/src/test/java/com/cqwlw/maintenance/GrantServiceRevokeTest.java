package com.cqwlw.maintenance;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.cqwlw.maintenance.entity.SysAuditLog;
import com.cqwlw.maintenance.entity.SysGrant;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.SysGrantMapper;
import com.cqwlw.maintenance.service.AuditLogService;
import com.cqwlw.maintenance.service.GrantService;
import com.cqwlw.maintenance.util.TimeUtil;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GrantServiceRevokeTest {

    private SysGrantMapper grantMapper;
    private EmployeeMapper employeeMapper;
    private AuditLogService auditLogService;
    private GrantService service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), SysGrant.class);
        grantMapper = mock(SysGrantMapper.class);
        employeeMapper = mock(EmployeeMapper.class);
        auditLogService = mock(AuditLogService.class);
        service = new GrantService(grantMapper, employeeMapper, auditLogService);
    }

    private SysGrant grant(String id, String status, LocalDateTime start, LocalDateTime end) {
        SysGrant g = new SysGrant();
        g.id = id;
        g.granteeId = "emp_1";
        g.permCode = "TEST";
        g.status = status;
        g.startAt = start;
        g.endAt = end;
        g.createdAt = TimeUtil.now().minusDays(30);
        return g;
    }

    @Test
    void revokeCarriesStatusPredicateAndSkipsAuditWhenAnotherReplicaWon() {
        // 副本 B 读到与副本 A 相同的 ACTIVE 到期授权；A 已抢先回收，B 的条件更新 affected==0
        SysGrant g = grant("grant_1", "ACTIVE",
                TimeUtil.now().minusDays(10), TimeUtil.now().minusDays(1));
        when(grantMapper.selectList(any())).thenReturn(List.of(g));
        when(grantMapper.update(any(), any())).thenReturn(0); // 另一副本已改状态

        assertEquals(0, service.revokeExpired());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<SysGrant>> cap = ArgumentCaptor.forClass(Wrapper.class);
        verify(grantMapper).update(any(), cap.capture());
        String sql = cap.getValue().getSqlSegment();
        assertTrue(sql.contains("status"),
                "回收更新必须带 status 状态谓词（值经占位符传递），实际 SQL: " + sql);
        verify(auditLogService, never()).append(any(SysAuditLog.class));
        verify(employeeMapper, never()).bumpScopeVersion(anyString());
    }

    @Test
    void activateCarriesStatusPredicateAndSkipsAuditWhenAffectedZero() {
        SysGrant g = grant("grant_2", "PENDING",
                TimeUtil.now().minusDays(1), TimeUtil.now().plusDays(10));
        when(grantMapper.selectList(any())).thenReturn(List.of(g));
        when(grantMapper.update(any(), any())).thenReturn(0);

        assertEquals(0, service.revokeExpired());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<SysGrant>> cap = ArgumentCaptor.forClass(Wrapper.class);
        verify(grantMapper).update(any(), cap.capture());
        String sql = cap.getValue().getSqlSegment();
        assertTrue(sql.contains("status"),
                "激活更新必须带 status 状态谓词（值经占位符传递），实际 SQL: " + sql);
        verify(auditLogService, never()).append(any(SysAuditLog.class));
    }

    @Test
    void revokeAppendsOneAuditOnAffectedOne() {
        SysGrant g = grant("grant_3", "ACTIVE",
                TimeUtil.now().minusDays(10), TimeUtil.now().minusDays(1));
        when(grantMapper.selectList(any())).thenReturn(List.of(g));
        when(grantMapper.update(any(), any())).thenReturn(1);

        assertEquals(1, service.revokeExpired());
        verify(auditLogService).append(any(SysAuditLog.class));
        verify(employeeMapper).bumpScopeVersion("emp_1");
    }
}
