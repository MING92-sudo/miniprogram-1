package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.HandoverOrder;
import com.cqwlw.maintenance.entity.HandoverSign;
import com.cqwlw.maintenance.service.HandoverService;
import com.cqwlw.maintenance.service.IdempotencyService;
import com.cqwlw.maintenance.util.JsonUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HandoverController {

    private final HandoverService handoverService;
    private IdempotencyService idempotencyService;

    public HandoverController(HandoverService handoverService) {
        this.handoverService = handoverService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setIdempotencyService(IdempotencyService idempotencyService) {
        this.idempotencyService = idempotencyService;
    }

    /** 起草选项：与小程序/管理端共用使用单位档案，避免两套自由文本。 */
    @RequirePerm(value = PermissionMatrix.HANDOVER_CREATE, access = RequirePerm.Access.WRITE)
    @GetMapping("/handovers/options")
    public ApiResponse<Map<String, Object>> options(HttpServletRequest req) {
        return ApiResponse.ok(handoverService.options());
    }

    /** 安装部发起移交（资料齐全后进入 PENDING_INST_REVIEW） */
    @RequirePerm(value = PermissionMatrix.HANDOVER_CREATE, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers")
    public ApiResponse<HandoverOrder> init(@RequestBody(required = false) Map<String, Object> body,
                                           HttpServletRequest req,
                                           @org.springframework.web.bind.annotation.RequestHeader(
                                                   value = "X-Idempotency-Key", required = false) String idemKey) {
        // executeDb 重放时把缓存 JSON 反序列化为 Map，action 必须返回 Map 才能同构重放；
        // 首次执行也统一走 Map，再转回实体，保证首次/重放响应结构一致。
        Map<String, Object> result = idempotencyService == null
                ? toMap(handoverService.init(body, empId(req)))
                : idempotencyService.executeDb(idemKey, body, req, () -> toMap(handoverService.init(body, empId(req))));
        return ApiResponse.ok(JsonUtil.MAPPER.convertValue(result, HandoverOrder.class));
    }

    private static Map<String, Object> toMap(HandoverOrder order) {
        return JsonUtil.MAPPER.convertValue(order,
                new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {
                });
    }

    @RequirePerm(value = PermissionMatrix.HANDOVER_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/handovers")
    public ApiResponse<Map<String, Object>> list(@RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String page,
                                                 @RequestParam(required = false) String size,
                                                 HttpServletRequest req) {
        Map<String, String> query = new java.util.HashMap<>();
        query.put("status", status == null ? "" : status);
        query.put("page", page == null ? "" : page);
        query.put("size", size == null ? "" : size);
        @SuppressWarnings("unchecked")
        java.util.Set<String> roles = (java.util.Set<String>) req.getAttribute(
                com.cqwlw.maintenance.auth.AuthInterceptor.ATTR_ROLES);
        return ApiResponse.ok(handoverService.list(query, roles));
    }

    /** 移交单详情 */
    @RequirePerm(value = PermissionMatrix.HANDOVER_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/handovers/{id}")
    public ApiResponse<Map<String, Object>> get(@PathVariable String id, HttpServletRequest req) {
        return ApiResponse.ok(handoverService.detail(id));
    }

    /** 提交 3 必传资料（缺一 422） */
    @RequirePerm(value = PermissionMatrix.HANDOVER_DOC_UPLOAD, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/submit-docs")
    public ApiResponse<HandoverOrder> submitDocs(@PathVariable String id,
                                                 @RequestBody(required = false) Map<String, Object> body,
                                                 HttpServletRequest req) {
        return ApiResponse.ok(idem(req, body, () -> handoverService.submitDocs(id, body)));
    }

    /** 维保部经理分配接收工程师 */
    @RequirePerm(value = PermissionMatrix.HANDOVER_RECEIVE, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/assign-receiver")
    public ApiResponse<HandoverOrder> assignReceiver(@PathVariable String id,
                                                     @RequestBody(required = false) Map<String, Object> body,
                                                     HttpServletRequest req) {
        return ApiResponse.ok(idem(req, body, () -> handoverService.assignReceiver(id, body)));
    }

    /** 兼容入口：与 checklist/submit 共用 74 项查验校验。 */
    @RequirePerm(value = PermissionMatrix.HANDOVER_INSPECT, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/inspect")
    public ApiResponse<HandoverOrder> submitInspect(@PathVariable String id,
                                                    @RequestBody(required = false) Map<String, Object> body,
                                                    HttpServletRequest req) {
        return ApiResponse.ok(idem(req, body, () -> handoverService.submitInspect(id, body)));
    }

    /** 安装部上传整改前后照片 */
    @RequirePerm(value = PermissionMatrix.HANDOVER_RECTIFY, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/rectify")
    public ApiResponse<HandoverOrder> submitRectify(@PathVariable String id,
                                                    @RequestBody(required = false) Map<String, Object> body,
                                                    HttpServletRequest req) {
        return ApiResponse.ok(idem(req, body, () -> handoverService.submitRectify(id, body, empId(req))));
    }

    /** 复验（通过回待确认） */
    @RequirePerm(value = PermissionMatrix.HANDOVER_INSPECT, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/recheck-rectify")
    public ApiResponse<HandoverOrder> recheckRectify(@PathVariable String id,
                                                     @RequestBody(required = false) Map<String, Object> body,
                                                     HttpServletRequest req) {
        return ApiResponse.ok(idem(req, body, () -> handoverService.recheckRectify(id, body, empId(req))));
    }

    /** 确认后归档。 */
    @RequirePerm(value = PermissionMatrix.HANDOVER_SIGN_MAINT, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/confirm")
    public ApiResponse<HandoverOrder> confirm(@PathVariable String id,
                                              @RequestBody(required = false) Map<String, Object> body,
                                              HttpServletRequest req) {
        return ApiResponse.ok(idem(req, body, () -> handoverService.confirm(id, body, empId(req))));
    }

    /** 仅节点授权角色可签字。 */
    @PostMapping("/handovers/{id}/sign")
    public ApiResponse<HandoverSign> sign(@PathVariable String id,
                                          @RequestBody(required = false) Map<String, Object> body,
                                          HttpServletRequest request) {
        return ApiResponse.ok(idem(request, body, () -> handoverService.signNode(id, body, empId(request), roles(request))));
    }

    @RequirePerm(value = PermissionMatrix.HANDOVER_REVIEW, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/review")
    public ApiResponse<HandoverOrder> review(@PathVariable String id,
                                             @RequestBody(required = false) Map<String, Object> body,
                                             HttpServletRequest request) {
        return ApiResponse.ok(idem(request, body, () -> handoverService.review(id, body, empId(request))));
    }

    @RequirePerm(value = PermissionMatrix.HANDOVER_VOID, access = RequirePerm.Access.WRITE)
    @PostMapping("/handovers/{id}/void")
    public ApiResponse<HandoverOrder> voidHandover(@PathVariable String id,
                                                   @RequestBody(required = false) Map<String, Object> body,
                                                   HttpServletRequest request) {
        return ApiResponse.ok(idem(request, body, () -> handoverService.voidHandover(id, body, empId(request))));
    }

    /** 写端点统一幂等：同一 X-Idempotency-Key 重放返回首次结果，避免双击/网络重试重复执行。 */
    private <T> T idem(HttpServletRequest req, Object body, java.util.function.Supplier<T> action) {
        String key = req.getHeader("X-Idempotency-Key");
        return idempotencyService == null ? action.get() : idempotencyService.executeDb(key, body, req, action);
    }

    private String empId(HttpServletRequest request) {
        return String.valueOf(request.getAttribute(com.cqwlw.maintenance.auth.AuthInterceptor.ATTR_EMP_ID));
    }

    @SuppressWarnings("unchecked")
    private java.util.Set<String> roles(HttpServletRequest request) {
        Object roles = request.getAttribute(com.cqwlw.maintenance.auth.AuthInterceptor.ATTR_ROLES);
        return roles instanceof java.util.Set<?> ? (java.util.Set<String>) roles : java.util.Set.of();
    }
}
