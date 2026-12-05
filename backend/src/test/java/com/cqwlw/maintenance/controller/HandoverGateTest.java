package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.HandoverCheck;
import com.cqwlw.maintenance.entity.HandoverCheckItem;
import com.cqwlw.maintenance.entity.HandoverOrder;
import com.cqwlw.maintenance.entity.HandoverRectification;
import com.cqwlw.maintenance.mapper.HandoverCheckItemMapper;
import com.cqwlw.maintenance.mapper.HandoverCheckMapper;
import com.cqwlw.maintenance.mapper.HandoverOrderMapper;
import com.cqwlw.maintenance.mapper.HandoverRectificationMapper;
import com.cqwlw.maintenance.mapper.HandoverSignMapper;
import com.cqwlw.maintenance.service.HandoverChecklistTemplate;
import com.cqwlw.maintenance.service.HandoverService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HandoverGateTest {

    private static MockHttpServletRequest req(String... roles) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setAttribute(AuthInterceptor.ATTR_ROLES, Set.of(roles));
        return r;
    }

    @Test
    void handoverInitGatedToInstPm() {
        HandoverService svc = mock(HandoverService.class);
        HandoverController c = new HandoverController(svc);
        for (String role : new String[]{"MAINT_TECH", "MAINT_SUP", "MAINT_MGR", "MAINT_QUALITY", "MAINT_BIZ",
                "INST_MGR", "INSTALLER"}) {
            BizException ex = PermissionProbe.deny(c, "init", req(role),
                    Map.class, HttpServletRequest.class, String.class);
            assertEquals(403, ex.getCode(), role);
        }
        verify(svc, never()).init(any(), any());
        when(svc.init(any(), any())).thenReturn(new HandoverOrder());
        PermissionProbe.allow(c, "init", req("INST_PM"), Map.class, HttpServletRequest.class, String.class);
        assertNotNull(c.init(Map.of("projectName", "演示项目"), req("INST_PM"), null));
        PermissionProbe.allow(c, "init", req("INST_CLERK"), Map.class, HttpServletRequest.class, String.class);
        assertNotNull(c.init(Map.of("projectName", "演示项目"), req("INST_CLERK"), null));
        verify(svc, times(2)).init(any(), any());
    }

    @Test
    void everyLegacyHandoverWriteRequiresItsOwnCapability() {
        HandoverService svc = mock(HandoverService.class);
        HandoverController c = new HandoverController(svc);
        for (String method : List.of("submitDocs", "assignReceiver", "submitInspect",
                "submitRectify", "recheckRectify", "confirm")) {
            BizException ex = PermissionProbe.deny(c, method, req("CLIENT_ADMIN"),
                    String.class, Map.class, HttpServletRequest.class);
            assertEquals(403, ex.getCode(), method);
        }
        org.mockito.Mockito.verifyNoInteractions(svc);
    }

    @Test
    void recheckUsesInspectCapabilityForBothEndpoints() {
        HandoverService handover = mock(HandoverService.class);
        HandoverController legacy = new HandoverController(handover);
        when(handover.recheckRectify(any(), any(), any())).thenReturn(new HandoverOrder());
        PermissionProbe.allow(legacy, "recheckRectify", req("MAINT_TECH"),
                String.class, Map.class, HttpServletRequest.class);
        assertNotNull(legacy.recheckRectify("h1", Map.of(), req("MAINT_TECH")));
        PermissionProbe.allow(legacy, "recheckRectify", req("INSTALLER"),
                String.class, Map.class, HttpServletRequest.class);
        assertNotNull(legacy.recheckRectify("h1", Map.of(), req("INSTALLER")));
        BizException denied = PermissionProbe.deny(legacy, "recheckRectify", req("INST_MGR"),
                String.class, Map.class, HttpServletRequest.class);
        assertEquals(403, denied.getCode());
        verify(handover, times(2)).recheckRectify(any(), any(), any());

        com.cqwlw.maintenance.service.HandoverChecklistService checklist =
                mock(com.cqwlw.maintenance.service.HandoverChecklistService.class);
        HandoverChecklistController items = new HandoverChecklistController(checklist,
                mock(com.cqwlw.maintenance.service.HandoverPdfService.class),
                mock(com.cqwlw.maintenance.mapper.HandoverRectificationMapper.class));
        when(checklist.recheckItem(any(), any(), any(), any())).thenReturn(new HandoverOrder());
        PermissionProbe.allow(items, "recheck", req("MAINT_TECH"),
                String.class, String.class, Map.class, HttpServletRequest.class);
        assertNotNull(items.recheck("h1", "r1", Map.of(), req("MAINT_TECH")));
        PermissionProbe.allow(items, "recheck", req("INSTALLER"),
                String.class, String.class, Map.class, HttpServletRequest.class);
        assertNotNull(items.recheck("h1", "r1", Map.of(), req("INSTALLER")));
        BizException itemDenied = PermissionProbe.deny(items, "recheck", req("INST_MGR"),
                String.class, String.class, Map.class, HttpServletRequest.class);
        assertEquals(403, itemDenied.getCode());
        verify(checklist, times(2)).recheckItem(any(), any(), any(), any());
    }

    @Test
    void naApprovalUsesMaintenanceSignCapability() {
        com.cqwlw.maintenance.service.HandoverChecklistService checklist =
                mock(com.cqwlw.maintenance.service.HandoverChecklistService.class);
        HandoverChecklistController items = new HandoverChecklistController(checklist,
                mock(com.cqwlw.maintenance.service.HandoverPdfService.class),
                mock(com.cqwlw.maintenance.mapper.HandoverRectificationMapper.class));
        when(checklist.naApprove(any(), any(), any())).thenReturn(new com.cqwlw.maintenance.entity.HandoverSign());
        PermissionProbe.allow(items, "naApprove", req("MAINT_MGR"),
                String.class, Map.class, HttpServletRequest.class);
        assertNotNull(items.naApprove("h1", Map.of(), req("MAINT_MGR")));
        BizException denied = PermissionProbe.deny(items, "naApprove", req("INST_MGR"),
                String.class, Map.class, HttpServletRequest.class);
        assertEquals(403, denied.getCode());
    }

    @Test
    void legacyInspectCannotBypass74Items() {
        HandoverOrderMapper orderMapper = mock(HandoverOrderMapper.class);
        HandoverCheckMapper checkMapper = mock(HandoverCheckMapper.class);
        HandoverCheckItemMapper itemMapper = mock(HandoverCheckItemMapper.class);
        HandoverRectificationMapper rectMapper = mock(HandoverRectificationMapper.class);
        HandoverSignMapper signMapper = mock(HandoverSignMapper.class);
        HandoverOrder order = new HandoverOrder();
        order.id = "h1";
        order.status = "INSPECTING";
        when(orderMapper.selectById("h1")).thenReturn(order);
        HandoverCheck check = new HandoverCheck();
        check.id = "hc1";
        check.handoverId = "h1";
        when(checkMapper.selectList(any())).thenReturn(List.of(check));
        when(itemMapper.selectCount(any())).thenReturn(74L);
        List<HandoverCheckItem> items = new ArrayList<>();
        for (HandoverChecklistTemplate.Item template : HandoverChecklistTemplate.items()) {
            HandoverCheckItem item = new HandoverCheckItem();
            item.id = "hi_" + template.no();
            item.checkId = check.id;
            item.itemNo = template.no();
            item.itemGroup = template.group();
            item.important = template.important();
            items.add(item);
        }
        when(itemMapper.selectList(any())).thenReturn(items);
        HandoverService service = new HandoverService(orderMapper, checkMapper, itemMapper, rectMapper, signMapper,
                mock(com.cqwlw.maintenance.mapper.ElevatorMapper.class),
                mock(com.cqwlw.maintenance.mapper.EmployeeMapper.class),
                mock(com.cqwlw.maintenance.mapper.WorkOrderMapper.class),
                mock(com.cqwlw.maintenance.service.DispatchService.class),
                mock(com.cqwlw.maintenance.service.HandoverArchiveSupport.class));
        HandoverController controller = new HandoverController(service);
        PermissionProbe.allow(controller, "submitInspect", req("MAINT_TECH"),
                String.class, Map.class, HttpServletRequest.class);

        BizException empty = assertThrows(BizException.class,
                () -> controller.submitInspect("h1", Map.of("items", List.of()), req("MAINT_TECH")));
        BizException unknown = assertThrows(BizException.class,
                () -> controller.submitInspect("h1", Map.of("items",
                        List.of(Map.of("itemNo", 1, "result", "UNKNOWN"))), req("MAINT_TECH")));

        assertEquals(422, empty.getCode());
        assertEquals(422, unknown.getCode());
        assertEquals("INSPECTING", order.status);
        verify(orderMapper, never()).updateById(any(HandoverOrder.class));
        verify(checkMapper, never()).insert(any(HandoverCheck.class));
        verify(checkMapper, never()).updateById(any(HandoverCheck.class));
        verify(itemMapper, never()).insert(any(HandoverCheckItem.class));
        verify(itemMapper, never()).updateById(any(HandoverCheckItem.class));
        verify(rectMapper, never()).insert(any(HandoverRectification.class));
    }

    @Test
    void confirmationActorComesFromAuthenticatedRequest() {
        HandoverService handover = mock(HandoverService.class);
        HandoverController handoverController = new HandoverController(handover);
        MockHttpServletRequest handoverRequest = req("MAINT_MGR");
        handoverRequest.setAttribute(AuthInterceptor.ATTR_EMP_ID, "emp_manager");
        when(handover.confirm(any(), any(), any())).thenReturn(new HandoverOrder());
        PermissionProbe.allow(handoverController, "confirm", handoverRequest,
                String.class, Map.class, HttpServletRequest.class);
        handoverController.confirm("h1", Map.of("confirmedById", "forged"), handoverRequest);
        verify(handover).confirm("h1", Map.of("confirmedById", "forged"), "emp_manager");
    }
}
