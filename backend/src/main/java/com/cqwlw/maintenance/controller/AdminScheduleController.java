package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.service.AdminScheduleService;
import com.cqwlw.maintenance.service.WorkOrderService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequirePerm(PermissionMatrix.CONSOLE_READ)
public class AdminScheduleController {

    private final AdminScheduleService scheduleService;
    private final com.cqwlw.maintenance.service.DispatchService dispatchService;
    private final WorkOrderService workOrderService;
    private com.cqwlw.maintenance.service.IdempotencyService idempotencyService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setIdempotencyService(com.cqwlw.maintenance.service.IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    public AdminScheduleController(AdminScheduleService scheduleService,
                                 com.cqwlw.maintenance.service.DispatchService dispatchService,
                                 WorkOrderService workOrderService) {
        this.scheduleService = scheduleService;
        this.dispatchService = dispatchService;
        this.workOrderService = workOrderService;
    }

    private <T> T idempotent(HttpServletRequest request, Object body, java.util.function.Supplier<T> action) {
        String key = request.getHeader("X-Idempotency-Key");
        return idempotencyService == null ? action.get()
                : idempotencyService.executeDb(key, body, request, action);
    }

    /** 到期投影：与自动派单同一基线的只读投影，解决 maintain_plan 表无数据（D-A1 不做批量生成）导致计划页恒空的问题。 */
    @GetMapping("/admin/plans/projection")
    public ApiResponse<Object> projection() {
        return ApiResponse.ok(dispatchService.dueProjection());
    }

    @GetMapping("/admin/plans")
    public ApiResponse<Map<String, Object>> list(
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String elevatorId,
            @RequestParam(required = false) String assignee,
            @RequestParam(required = false) String page,
            @RequestParam(required = false) String size) {
        return ApiResponse.ok(scheduleService.listPlans(Map.of(
                "dateFrom", nz(dateFrom), "dateTo", nz(dateTo), "status", nz(status),
                "elevatorId", nz(elevatorId), "assignee", nz(assignee),
                "page", nz(page), "size", nz(size))));
    }

    @RequirePerm(PermissionMatrix.CONSOLE_WRITE)
    @PostMapping("/admin/plans/generate")
    public ApiResponse<Map<String, Object>> generate(@RequestBody(required = false) Map<String, Object> body,
                                                     HttpServletRequest request) {
        Map<String, Object> b = body == null ? Map.of() : body;
        return ApiResponse.ok(idempotent(request, b, () -> scheduleService.generatePlans(
                str(b, "dateFrom"), str(b, "dateTo"), str(b, "useUnitId"))));
    }

    @GetMapping("/admin/plans/schedule-suggestion")
    public ApiResponse<Map<String, Object>> suggestion(@RequestParam String planId) {
        return ApiResponse.ok(scheduleService.suggestion(planId));
    }

    @GetMapping("/admin/plans/conflicts")
    public ApiResponse<Map<String, Object>> conflicts(@RequestParam String planId) {
        return ApiResponse.ok(scheduleService.conflicts(planId));
    }

    @GetMapping("/admin/plans/delays")
    public ApiResponse<Map<String, Object>> delays(@RequestParam(required = false) String status) {
        return ApiResponse.ok(scheduleService.listDelays(nz(status)));
    }

    @GetMapping("/admin/plans/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable String id) {
        return ApiResponse.ok(scheduleService.planDetail(id));
    }

    @RequirePerm(PermissionMatrix.CONSOLE_WRITE)
    @PutMapping("/admin/plans/{id}/assign")
    public ApiResponse<Map<String, Object>> assign(@PathVariable String id,
                                                   @RequestBody Map<String, Object> body,
                                                   HttpServletRequest request) {
        return ApiResponse.ok(idempotent(request, body, () -> scheduleService.assign(id,
                str(body, "principalId"), str(body, "assistantId"), str(body, "planDate"))));
    }

    @RequirePerm(PermissionMatrix.CONSOLE_WRITE)
    @PostMapping("/admin/plans/{id}/delay")
    public ApiResponse<Map<String, Object>> delay(@PathVariable String id,
                                                  @RequestBody Map<String, Object> body,
                                                  HttpServletRequest request) {
        return ApiResponse.ok(idempotent(request, body, () -> scheduleService.applyDelay(id, str(body, "reason"),
                intOrNull(body.get("delayDays")), str(body, "expectedDate"),
                String.valueOf(request.getAttribute(AuthInterceptor.ATTR_EMP_ID)))));
    }

    @RequirePerm(PermissionMatrix.CONSOLE_WRITE)
    @PutMapping("/admin/plans/delays/{id}/decide")
    public ApiResponse<Map<String, Object>> decide(@PathVariable String id,
                                                   @RequestBody Map<String, Object> body,
                                                   HttpServletRequest request) {
        boolean approved = Boolean.parseBoolean(String.valueOf(body.get("approved")));
        return ApiResponse.ok(idempotent(request, body, () -> scheduleService.decideDelay(id, approved,
                str(body, "comment"), String.valueOf(request.getAttribute(AuthInterceptor.ATTR_EMP_ID)))));
    }

    /** 未认领 PENDING 幂等 ok。 */
    @RequirePerm(value = PermissionMatrix.ORDER_DISPATCH, access = RequirePerm.Access.WRITE)
    @PostMapping("/admin/orders/{id}/release-to-pool")
    public ApiResponse<Map<String, Object>> releaseToPool(@PathVariable String id,
                                                          HttpServletRequest request) {
        return ApiResponse.ok(idempotent(request, Map.of(), () -> workOrderService.releaseToPool(id,
                String.valueOf(request.getAttribute(AuthInterceptor.ATTR_EMP_ID)))));
    }

    /** 管理端派单：仅未认领 PENDING 工单可指定主维保；已签到/已指派可先退回池。 */
    @RequirePerm(value = PermissionMatrix.ORDER_DISPATCH, access = RequirePerm.Access.WRITE)
    @PostMapping("/admin/orders/{id}/assign")
    public ApiResponse<Map<String, Object>> assignOrder(@PathVariable String id,
                                                        @RequestBody(required = false) Map<String, Object> body,
                                                        HttpServletRequest request) {
        Map<String, Object> b = body == null ? Map.of() : body;
        return ApiResponse.ok(idempotent(request, b, () -> workOrderService.assignPrincipal(id,
                str(b, "workerId"), str(b, "reason"),
                String.valueOf(request.getAttribute(AuthInterceptor.ATTR_EMP_ID)))));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null ? "" : String.valueOf(v).trim();
    }

    private static Integer intOrNull(Object v) {
        if (v == null) {
            return null;
        }
        try {
            return Integer.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
