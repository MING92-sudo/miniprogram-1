package com.cqwlw.maintenance.auth;

import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.mapper.SysUserRoleMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 快捷动作必须与路由白名单/权限矩阵同口径（权限面=渲染面）：CLIENT 不得下发维保子包页面； */
class MiniappMenuQuickActionsTest {

    private MiniappMenuService svc() {
        MaintainRecordMapper records = mock(MaintainRecordMapper.class);
        when(records.selectCount(any())).thenReturn(0L);
        MiniappMenuService service = new MiniappMenuService(records, mock(SysUserRoleMapper.class), mock(ElevatorMapper.class));
        service.setPermissionService(SeedPermissionService.create());
        return service;
    }

    @SuppressWarnings("unchecked")
    private List<String> qaPaths(Set<String> roles) {
        Map<String, Object> out = svc().menusOf(roles, null, null);
        return ((List<Map<String, Object>>) out.get("quickActions")).stream()
                .map(q -> String.valueOf(q.get("path"))).collect(Collectors.toList());
    }

    @Test
    void clientQuickActionsStayInClientScope() {
        List<String> paths = qaPaths(Set.of("CLIENT_ADMIN"));
        assertTrue(paths.stream().noneMatch(p -> p.startsWith("/pkg-maintenance/")),
                "CLIENT 快捷动作不得指向维保子包（守卫必 403）");
        assertTrue(paths.contains("/pkg-client/pages/todo/index"), "CLIENT 待办签字入口保留");
    }

    @Test
    @SuppressWarnings("unchecked")
    void clientQuickActionsIncludeReportExcludeEvaluate() {
        for (String role : List.of("CLIENT_ADMIN", "CLIENT_SIGNER")) {
            Map<String, Object> out = svc().menusOf(Set.of(role), null, null);
            List<Map<String, Object>> qa = (List<Map<String, Object>>) out.get("quickActions");
            assertTrue(qa.stream().anyMatch(a -> "report".equals(a.get("key"))), role + " 一键报修入口重开");
            assertEquals("/pages/order/report/index",
                    String.valueOf(qa.stream().filter(a -> "report".equals(a.get("key"))).findFirst().orElseThrow().get("path")),
                    role + " 报修入口指向共用报修页（页内按主体分流 /unit/faults）");
            assertTrue(qa.stream().noneMatch(a -> "emergency".equals(a.get("key"))), role + " 急修进度入口仍下线");
            assertTrue(qa.stream().anyMatch(a -> "todo".equals(a.get("key"))), role + " 待办签字保留");
            assertTrue(qa.stream().anyMatch(a -> "elevators".equals(a.get("key"))), role + " 我的电梯保留");
            assertTrue(qa.stream().noneMatch(a -> String.valueOf(a.get("path")).startsWith("/pkg-maintenance/")),
                    role + " 不得指向维保子包");
            Map<String, Object> actions = (Map<String, Object>) out.get("actions");
            assertFalse(actions.containsKey("client:evaluate"), role + " BUTTON_CODES 删 client:evaluate（评价入口下线）");
            assertEquals(Boolean.TRUE, actions.get("client:report"), role + " client:report 重开后下发且为 Y");
            assertEquals(Boolean.TRUE, actions.get("client:sign"), role + " client:sign 保留且为 Y（T2 最小集）");
        }
    }

    @Test
    void maintTechIncludesReadonlyPlan() {
        List<String> paths = qaPaths(Set.of("MAINT_TECH"));
        assertTrue(paths.contains("/pkg-maintenance/pages/plan/index"), "TECH 有 plan:view=C，可看只读计划");
    }

    @Test
    void maintenanceQuickActionsExcludeRemovedFiling() {
        for (String role : List.of("MAINT_TECH", "MAINT_SUP", "MAINT_MGR", "MAINT_BIZ", "PLATFORM_ADMIN")) {
            List<String> paths = qaPaths(Set.of(role));
            assertTrue(paths.stream().noneMatch(p -> p.contains("filing")), role + " 不得收到已移除的外接建档入口");
        }
    }

    @Test
    void maintSupIncludesPlan() {
        assertTrue(qaPaths(Set.of("MAINT_SUP")).stream().anyMatch(p -> p.contains("/plan/index")));
    }

    @Test
    void maintMgrIncludesPlan() {
        assertTrue(qaPaths(Set.of("MAINT_MGR")).stream().anyMatch(p -> p.contains("/plan/index")));
    }

    @Test
    void instQaMatchesRouteRoles() {
        List<String> clerk = qaPaths(Set.of("INST_CLERK"));
        assertTrue(clerk.stream().anyMatch(p -> p.contains("/create/index")), "CLERK 有 handover:create");
        assertTrue(clerk.stream().anyMatch(p -> p.contains("/upload/index")));
        List<String> mgr = qaPaths(Set.of("INST_MGR"));
        assertTrue(mgr.stream().noneMatch(p -> p.contains("/create/index") || p.contains("/upload/index")),
                "MGR 无 create/upload 路由角色");
        List<String> pm = qaPaths(Set.of("INST_PM"));
        assertTrue(pm.stream().anyMatch(p -> p.contains("/create/index")));
        assertTrue(pm.stream().anyMatch(p -> p.contains("/upload/index")));
    }

    @Test
    void noUnimplementedScanDeepLink() {
        assertTrue(qaPaths(Set.of("MAINT_TECH")).stream().noneMatch(p -> p.contains("mode=scan")),
                "扫码开工深链未实现（docs/12 C-17），不得下发");
    }
}