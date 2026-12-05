package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.PermissionCatalogService;
import com.cqwlw.maintenance.auth.PermissionCatalogService.CapabilityDef;
import com.cqwlw.maintenance.auth.PermissionCatalogService.RoleDef;
import com.cqwlw.maintenance.auth.PermissionCatalogService.Snapshot;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.PermissionService;
import com.cqwlw.maintenance.common.BizException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PermissionMatrixControllerTest {

    @Test
    void staticModeReturnsProjection() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        PermissionService service = mock(PermissionService.class);
        when(catalog.isLoaded()).thenReturn(false);
        when(service.capabilities()).thenReturn(List.of("handover:view", "console:read"));
        when(service.state(anyString(), anyString())).thenReturn(PermissionMatrix.TriState.DENY);
        when(service.state("PLATFORM_ADMIN", "handover:view")).thenReturn(PermissionMatrix.TriState.Y);
        PermissionMatrixController controller = new PermissionMatrixController(catalog, service);

        Map<String, Object> data = controller.matrix().getData();
        assertEquals(13, ((List<?>) data.get("roles")).size());
        assertEquals(2, ((List<?>) data.get("capabilities")).size());
        Map<?, ?> states = (Map<?, ?>) data.get("states");
        assertEquals("Y", ((Map<?, ?>) states.get("handover:view")).get("PLATFORM_ADMIN"));
    }

    @Test
    void snapshotModeReturnsSnapshot() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        when(catalog.isLoaded()).thenReturn(true);
        RoleDef role = new RoleDef("MAINT_TECH", "维保人员", "MAINT", "EMPLOYEE", false, "MAINT_SUP", false);
        CapabilityDef cap = new CapabilityDef("handover:view", "handover", "查看移交", "READ");
        Snapshot snapshot = new Snapshot(List.of(role), List.of(cap),
                Map.of("handover:view", Map.of("MAINT_TECH", PermissionMatrix.TriState.Y)));
        when(catalog.snapshot()).thenReturn(snapshot);
        PermissionMatrixController controller = new PermissionMatrixController(catalog, mock(PermissionService.class));

        Map<String, Object> data = controller.matrix().getData();
        assertEquals(1, ((List<?>) data.get("roles")).size());
        assertEquals("Y", ((Map<?, ?>) ((Map<?, ?>) data.get("states")).get("handover:view")).get("MAINT_TECH"));
    }

    @Test
    void updateRejectedInStaticMode() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        when(catalog.isLoaded()).thenReturn(false);
        PermissionMatrixController controller = new PermissionMatrixController(catalog, mock(PermissionService.class));
        BizException ex = assertThrows(BizException.class, () -> controller.update("MAINT_TECH",
                Map.<String, Object>of("states", Map.of("handover:view", "Y")), new MockHttpServletRequest()));
        assertEquals(409, ex.getCode());
    }

    @Test
    void updateDelegates() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        when(catalog.isLoaded()).thenReturn(true);
        PermissionMatrixController controller = new PermissionMatrixController(catalog, mock(PermissionService.class));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AuthInterceptor.ATTR_EMP_ID, "emp_admin");

        controller.update("MAINT_TECH", Map.<String, Object>of("states", Map.of("handover:view", "Y")), request);

        verify(catalog).updateRoleCapabilities("MAINT_TECH", Map.of("handover:view", "Y"), "emp_admin");
    }
}
