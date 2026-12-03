package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.MultiRoleGate;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RoleCatalog;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.service.ContractService;
import com.cqwlw.maintenance.util.AmountMask;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class ContractController {

    private final ContractService contractService;

    public ContractController(ContractService contractService) {
        this.contractService = contractService;
    }

    @GetMapping("/contracts")
    public ApiResponse<List<Map<String, Object>>> list(HttpServletRequest request) {
        requireRead(request);
        List<Map<String, Object>> rows = contractService.listView();
        AmountMask.maskList(rows, AmountMask.full(MultiRoleGate.roles(request)), "amount");
        return ApiResponse.ok(rows);
    }

    @PostMapping("/contracts")
    public ApiResponse<MaintenanceContract> create(@RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        requireWrite(request);
        return ApiResponse.ok(contractService.create(body));
    }

    @PostMapping("/contracts/{id}/terminate")
    public ApiResponse<Map<String, Object>> terminate(@PathVariable String id,
                                                      @RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        requireWrite(request);
        contractService.terminate(id, body, actor(request));
        return ApiResponse.ok(maskedView(id, request));
    }

    @PostMapping("/contracts/{id}/renew")
    public ApiResponse<Map<String, Object>> renew(@PathVariable String id,
                                                  @RequestBody(required = false) Map<String, Object> body,
                                                  HttpServletRequest request) {
        requireWrite(request);
        MaintenanceContract created = contractService.renew(id, body, actor(request));
        return ApiResponse.ok(maskedView(created.id, request));
    }

    @PutMapping("/contracts/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable String id,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        requireWrite(request);
        Map<String, Object> result = contractService.update(id, body, actor(request));
        result.put("contract", maskedView(id, request));
        return ApiResponse.ok(result);
    }

    private Map<String, Object> maskedView(String id, HttpServletRequest request) {
        Map<String, Object> view = contractService.getView(id);
        AmountMask.mask(view, AmountMask.full(MultiRoleGate.roles(request)), "amount");
        return view;
    }

    @GetMapping("/contracts/{id}")
    public ApiResponse<Map<String, Object>> get(@PathVariable String id, HttpServletRequest request) {
        requireRead(request);
        Map<String, Object> row = contractService.getView(id);
        AmountMask.mask(row, AmountMask.full(MultiRoleGate.roles(request)), "amount");
        return ApiResponse.ok(row);
    }

    private static void requireRead(HttpServletRequest request) {
        if (allows(request, PermissionMatrix.CONTRACT_VIEW, PermissionMatrix.CONTRACT_READ, true)) {
            return;
        }
        throw new BizException(403, "仅可查看合同");
    }

    private static String actor(HttpServletRequest request) {
        Object value = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        return value == null ? "" : String.valueOf(value);
    }

    private static void requireWrite(HttpServletRequest request) {
        if (allows(request, PermissionMatrix.CONTRACT_EDIT, PermissionMatrix.CONTRACT_WRITE, false)) {
            return;
        }
        throw new BizException(403, "仅维保商务可维护合同");
    }

    /** 新旧权限码取并集：新矩阵支持 C 级只读，旧码保留安装经理等既有读权限。 */
    private static boolean allows(HttpServletRequest request, String newCode, String legacyCode, boolean allowConditional) {
        for (String raw : MultiRoleGate.roles(request)) {
            String role = RoleCatalog.canonical(raw);
            if (role != null) {
                PermissionMatrix.TriState state = PermissionMatrix.state(role, newCode);
                if (state == PermissionMatrix.TriState.Y
                        || (allowConditional && state == PermissionMatrix.TriState.C)) {
                    return true;
                }
            }
            if (PermissionMatrix.allows(raw, legacyCode)) {
                return true;
            }
        }
        return false;
    }
}
