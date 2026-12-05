package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.MultiRoleGate;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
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
    /** 写接口幂等（setter 注入，保持既有构造器签名）。 */
    private com.cqwlw.maintenance.service.IdempotencyService idempotencyService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setIdempotencyService(com.cqwlw.maintenance.service.IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    public ContractController(ContractService contractService) {
        this.contractService = contractService;
    }

    private <T> T idempotent(HttpServletRequest request, Object body, java.util.function.Supplier<T> action) {
        String key = request.getHeader("X-Idempotency-Key");
        return idempotencyService == null ? action.get()
                : idempotencyService.executeDb(key, body, request, action);
    }

    @RequirePerm(value = PermissionMatrix.CONTRACT_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/contracts")
    public ApiResponse<List<Map<String, Object>>> list(HttpServletRequest request) {
        List<Map<String, Object>> rows = contractService.listView();
        AmountMask.maskList(rows, AmountMask.full(MultiRoleGate.roles(request)), "amount");
        return ApiResponse.ok(rows);
    }

    @RequirePerm(PermissionMatrix.CONTRACT_EDIT)
    @PostMapping("/contracts")
    public ApiResponse<MaintenanceContract> create(@RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        return ApiResponse.ok(idempotent(request, body, () -> contractService.create(body)));
    }

    /** 存量合同补挂项目。 */
    @RequirePerm(PermissionMatrix.CONTRACT_EDIT)
    @PostMapping("/contracts/{id}/attach-project")
    public ApiResponse<Map<String, Object>> attachProject(@PathVariable String id,
                                                          @RequestBody(required = false) Map<String, Object> body,
                                                          HttpServletRequest request) {
        Map<String, Object> b = body == null ? Map.of() : body;
        idempotent(request, b, () -> contractService.attachProject(id,
                b.get("projectId") == null ? "" : String.valueOf(b.get("projectId")), actor(request)));
        return ApiResponse.ok(maskedView(id, request));
    }

    /** 存量合同设置覆盖电梯（整体替换）。 */
    @RequirePerm(PermissionMatrix.CONTRACT_EDIT)
    @PostMapping("/contracts/{id}/cover-elevators")
    public ApiResponse<Map<String, Object>> coverElevators(@PathVariable String id,
                                                           @RequestBody(required = false) Map<String, Object> body,
                                                           HttpServletRequest request) {
        Map<String, Object> b = body == null ? Map.of() : body;
        Object raw = b.get("elevatorIds");
        java.util.List<String> ids = raw instanceof java.util.List<?> list
                ? list.stream().map(String::valueOf).toList() : java.util.List.of();
        return ApiResponse.ok(idempotent(request, b,
                () -> contractService.coverElevators(id, ids, actor(request))));
    }

    @RequirePerm(PermissionMatrix.CONTRACT_EDIT)
    @PostMapping("/contracts/{id}/terminate")
    public ApiResponse<Map<String, Object>> terminate(@PathVariable String id,
                                                      @RequestBody(required = false) Map<String, Object> body,
                                                      HttpServletRequest request) {
        idempotent(request, body, () -> contractService.terminate(id, body, actor(request)));
        return ApiResponse.ok(maskedView(id, request));
    }

    @RequirePerm(PermissionMatrix.CONTRACT_EDIT)
    @PostMapping("/contracts/{id}/renew")
    public ApiResponse<Map<String, Object>> renew(@PathVariable String id,
                                                  @RequestBody(required = false) Map<String, Object> body,
                                                  HttpServletRequest request) {
        MaintenanceContract created = idempotent(request, body,
                () -> contractService.renew(id, body, actor(request)));
        return ApiResponse.ok(maskedView(created.id, request));
    }

    @RequirePerm(PermissionMatrix.CONTRACT_EDIT)
    @PutMapping("/contracts/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable String id,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        Map<String, Object> result = new java.util.LinkedHashMap<>(idempotent(request, body,
                () -> contractService.update(id, body, actor(request))));
        result.put("contract", maskedView(id, request));
        return ApiResponse.ok(result);
    }

    private Map<String, Object> maskedView(String id, HttpServletRequest request) {
        Map<String, Object> view = contractService.getView(id);
        AmountMask.mask(view, AmountMask.full(MultiRoleGate.roles(request)), "amount");
        return view;
    }

    @RequirePerm(value = PermissionMatrix.CONTRACT_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/contracts/{id}")
    public ApiResponse<Map<String, Object>> get(@PathVariable String id, HttpServletRequest request) {
        Map<String, Object> row = contractService.getView(id);
        AmountMask.mask(row, AmountMask.full(MultiRoleGate.roles(request)), "amount");
        return ApiResponse.ok(row);
    }

    private static String actor(HttpServletRequest request) {
        Object value = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        return value == null ? "" : String.valueOf(value);
    }
}
