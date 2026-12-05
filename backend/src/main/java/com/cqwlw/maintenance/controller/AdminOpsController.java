package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.SysAuditLog;
import com.cqwlw.maintenance.service.AuditLogService;
import com.cqwlw.maintenance.service.HandoverReminderService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 运维触发入口：仅平台管理员；与服务定时任务共享同一幂等/防重逻辑。 */
@RestController
public class AdminOpsController {

    private final HandoverReminderService handoverReminderService;
    private final AuditLogService auditLogService;

    public AdminOpsController(HandoverReminderService handoverReminderService,
                              AuditLogService auditLogService) {
        this.handoverReminderService = handoverReminderService;
        this.auditLogService = auditLogService;
    }

    @RequirePerm(value = PermissionMatrix.CONFIG_MANAGE, access = RequirePerm.Access.WRITE)
    @PostMapping("/admin/handovers/remind-now")
    public ApiResponse<Map<String, Object>> remindHandovers(HttpServletRequest request) {
        int sent = handoverReminderService.remindStale();
        SysAuditLog entry = new SysAuditLog();
        Object actor = request.getAttribute(AuthInterceptor.ATTR_EMP_ID);
        Object role = request.getAttribute(AuthInterceptor.ATTR_ROLE);
        entry.actorId = actor == null ? null : String.valueOf(actor);
        entry.actorRole = role == null ? null : String.valueOf(role);
        entry.action = "HANDOVER_REMIND_MANUAL";
        entry.target = "handover";
        entry.result = "SUCCESS";
        entry.reason = "sent=" + sent;
        auditLogService.append(entry);
        return ApiResponse.ok(Map.of("sent", sent));
    }
}
