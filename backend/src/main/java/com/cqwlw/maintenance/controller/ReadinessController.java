package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.service.ReadinessService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 上线/演示就绪检查与数据质量总览（管理端）。 */
@RestController
public class ReadinessController {

    private final ReadinessService readinessService;

    public ReadinessController(ReadinessService readinessService) {
        this.readinessService = readinessService;
    }

    @RequirePerm(value = PermissionMatrix.CONFIG_MANAGE, access = RequirePerm.Access.READ)
    @GetMapping("/admin/readiness")
    public ApiResponse<Map<String, Object>> readiness() {
        return ApiResponse.ok(readinessService.overview());
    }

    @RequirePerm(value = PermissionMatrix.CONFIG_MANAGE, access = RequirePerm.Access.READ)
    @GetMapping("/admin/data-quality/overview")
    public ApiResponse<Map<String, Object>> dataQuality() {
        return ApiResponse.ok(readinessService.overview());
    }
}
