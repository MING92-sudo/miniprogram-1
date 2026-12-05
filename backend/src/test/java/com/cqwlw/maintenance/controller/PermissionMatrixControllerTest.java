package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.PermissionCatalogService;
import com.cqwlw.maintenance.auth.PermissionCatalogService.CapabilityDef;
import com.cqwlw.maintenance.auth.PermissionCatalogService.RoleDef;
import com.cqwlw.maintenance.auth.PermissionCatalogService.Snapshot;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.common.BizException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PermissionMatrixControllerTest {

    @Test
    void snapshotModeReturnsSnapshot() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        when(catalog.isLoaded()).thenReturn(true);
        RoleDef role = new RoleDef("MAINT_TECH", "维保人员", "MAINT", "EMPLOYEE", false, "MAINT_SUP", false);
        CapabilityDef cap = new CapabilityDef("handover:view", "handover", "查看移交", "READ");
        Snapshot snapshot = new Snapshot(List.of(role), List.of(cap),
                Map.of("handover:view", Map.of("MAINT_TECH", PermissionMatrix.TriState.Y)));
        when(catalog.snapshot()).thenReturn(snapshot);
        PermissionMatrixController controller = new PermissionMatrixController(catalog);

        Map<String, Object> data = controller.matrix().getData();
        assertEquals(1, ((List<?>) data.get("roles")).size());
        assertEquals("Y", ((Map<?, ?>) ((Map<?, ?>) data.get("states")).get("handover:view")).get("MAINT_TECH"));
    }

    @Test
    void unloadedCatalogReturns503() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        when(catalog.isLoaded()).thenReturn(false);
        PermissionMatrixController controller = new PermissionMatrixController(catalog);
        BizException ex = assertThrows(BizException.class, controller::matrix);
        assertEquals(503, ex.getCode());
    }

    @Test
    void updateRejectedWhenCatalogUnloaded() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        when(catalog.isLoaded()).thenReturn(false);
        PermissionMatrixController controller = new PermissionMatrixController(catalog);
        BizException ex = assertThrows(BizException.class, () -> controller.update("MAINT_TECH",
                Map.<String, Object>of("states", Map.of("handover:view", "Y")), new MockHttpServletRequest()));
        assertEquals(409, ex.getCode());
    }

    @Test
    void updateDelegates() {
        PermissionCatalogService catalog = mock(PermissionCatalogService.class);
        when(catalog.isLoaded()).thenReturn(true);
        PermissionMatrixController controller = new PermissionMatrixController(catalog);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(AuthInterceptor.ATTR_EMP_ID, "emp_admin");
        request.setAttribute(AuthInterceptor.ATTR_ROLE, "PLATFORM_ADMIN");

        controller.update("MAINT_TECH", Map.<String, Object>of("states", Map.of("handover:view", "Y")), request);

        verify(catalog).updateRoleCapabilities("MAINT_TECH", Map.of("handover:view", "Y"),
                "emp_admin", "PLATFORM_ADMIN");
    }
}
