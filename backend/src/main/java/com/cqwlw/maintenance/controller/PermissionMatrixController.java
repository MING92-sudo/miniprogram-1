package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.PermissionCatalogService;
import com.cqwlw.maintenance.auth.PermissionCatalogService.CapabilityDef;
import com.cqwlw.maintenance.auth.PermissionCatalogService.Snapshot;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.PermissionService;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.auth.RoleCatalog;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.BizException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 管理端权限矩阵：db 模式读快照并可编辑；static 回退模式只读。 */
@RestController
public class PermissionMatrixController {

    private final PermissionCatalogService catalog;
    private final PermissionService permissionService;

    public PermissionMatrixController(PermissionCatalogService catalog, PermissionService permissionService) {
        this.catalog = catalog;
        this.permissionService = permissionService;
    }

    @GetMapping("/admin/permissions/matrix")
    @RequirePerm(value = PermissionMatrix.ROLE_ASSIGN, access = RequirePerm.Access.READ)
    public ApiResponse<Map<String, Object>> matrix() {
        return ApiResponse.ok(catalog.isLoaded() ? fromSnapshot(catalog.snapshot()) : fromService());
    }

    @PutMapping("/admin/roles/{role}/capabilities")
    @RequirePerm(value = PermissionMatrix.ROLE_ASSIGN, access = RequirePerm.Access.WRITE)
    public ApiResponse<Map<String, Object>> update(@PathVariable String role,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        if (!catalog.isLoaded()) {
            throw new BizException(409, "静态回退模式只读");
        }
        Object raw = body == null ? null : body.get("states");
        if (!(raw instanceof Map<?, ?> map)) {
            throw new BizException(422, "states 必填");
        }
        Map<String, String> states = new LinkedHashMap<>();
        map.forEach((key, value) -> states.put(String.valueOf(key), value == null ? "DENY" : String.valueOf(value)));
        Object actor = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        catalog.updateRoleCapabilities(role, states, actor == null ? "system" : String.valueOf(actor));
        return ApiResponse.ok(Map.of("ok", true));
    }

    private static Map<String, Object> fromSnapshot(Snapshot snapshot) {
        List<Map<String, Object>> roles = snapshot.roles().stream()
                .map(r -> roleMap(r.code(), r.name(), r.department(), r.adminConsole(), r.builtin()))
                .toList();
        List<Map<String, Object>> capabilities = snapshot.capabilities().stream()
                .map(PermissionMatrixController::capabilityMap)
                .toList();
        Map<String, Object> states = new LinkedHashMap<>();
        snapshot.states().forEach((code, row) -> {
            Map<String, String> values = new LinkedHashMap<>();
            row.forEach((role, state) -> {
                if (state == PermissionMatrix.TriState.Y || state == PermissionMatrix.TriState.C) {
                    values.put(role, state.name());
                }
            });
            if (!values.isEmpty()) {
                states.put(code, values);
            }
        });
        return matrix(roles, capabilities, states);
    }

    private Map<String, Object> fromService() {
        List<Map<String, Object>> roles = RoleCatalog.canonicalCodes().stream()
                .map(code -> {
                    RoleCatalog.Role role = RoleCatalog.canonicalRole(code);
                    return roleMap(code, role.name(), role.department(), role.adminConsole(),
                            RoleCatalog.PLATFORM_ADMIN.equals(code));
                })
                .toList();
        List<String> codes = permissionService.capabilities();
        List<Map<String, Object>> capabilities = codes.stream()
                .map(code -> capabilityMap(new CapabilityDef(code, code.split(":")[0], code, "ACTION")))
                .toList();
        Map<String, Object> states = new LinkedHashMap<>();
        for (String code : codes) {
            Map<String, String> values = new LinkedHashMap<>();
            for (String role : RoleCatalog.canonicalCodes()) {
                PermissionMatrix.TriState state = permissionService.state(role, code);
                if (state == PermissionMatrix.TriState.Y || state == PermissionMatrix.TriState.C) {
                    values.put(role, state.name());
                }
            }
            if (!values.isEmpty()) {
                states.put(code, values);
            }
        }
        return matrix(roles, capabilities, states);
    }

    private static Map<String, Object> roleMap(String code, String name, String department,
                                               boolean adminConsole, boolean builtin) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("name", name);
        m.put("department", department);
        m.put("adminConsole", adminConsole);
        m.put("builtin", builtin);
        return m;
    }

    private static Map<String, Object> capabilityMap(CapabilityDef cap) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", cap.code());
        m.put("module", cap.module());
        m.put("name", cap.name());
        m.put("access", cap.access());
        return m;
    }

    private static Map<String, Object> matrix(List<Map<String, Object>> roles,
                                              List<Map<String, Object>> capabilities,
                                              Map<String, Object> states) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("roles", roles);
        out.put("capabilities", capabilities);
        out.put("states", states);
        return out;
    }
}
