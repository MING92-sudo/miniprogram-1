package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.PermissionCatalogService;
import com.cqwlw.maintenance.auth.PermissionCatalogService.CapabilityDef;
import com.cqwlw.maintenance.auth.PermissionCatalogService.Snapshot;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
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

/** 管理端权限矩阵：读数据库快照并可编辑。 */
@RestController
public class PermissionMatrixController {

    private final PermissionCatalogService catalog;

    public PermissionMatrixController(PermissionCatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/admin/permissions/matrix")
    @RequirePerm(value = PermissionMatrix.ROLE_ASSIGN, access = RequirePerm.Access.READ)
    public ApiResponse<Map<String, Object>> matrix() {
        if (!catalog.isLoaded()) {
            throw new BizException(503, "权限目录未加载");
        }
        return ApiResponse.ok(fromSnapshot(catalog.snapshot()));
    }

    @PutMapping("/admin/roles/{role}/capabilities")
    @RequirePerm(value = PermissionMatrix.ROLE_ASSIGN, access = RequirePerm.Access.WRITE)
    public ApiResponse<Map<String, Object>> update(@PathVariable String role,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        if (!catalog.isLoaded()) {
            throw new BizException(409, "权限目录未加载");
        }
        Object raw = body == null ? null : body.get("states");
        if (!(raw instanceof Map<?, ?> map)) {
            throw new BizException(422, "states 必填");
        }
        Map<String, String> states = new LinkedHashMap<>();
        map.forEach((key, value) -> states.put(String.valueOf(key), value == null ? "DENY" : String.valueOf(value)));
        Object actor = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        Object actorRole = request.getAttribute(AuthInterceptor.ATTR_ROLE);
        catalog.updateRoleCapabilities(role, states,
                actor == null ? "system" : String.valueOf(actor),
                actorRole == null ? null : String.valueOf(actorRole));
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
