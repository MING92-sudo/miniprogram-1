package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.service.FileGovernanceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 文件引用治理与留存报告（只读，不删除）。 */
@RestController
public class AdminFileGovernanceController {

    private final FileGovernanceService fileGovernanceService;

    public AdminFileGovernanceController(FileGovernanceService fileGovernanceService) {
        this.fileGovernanceService = fileGovernanceService;
    }

    @RequirePerm(value = PermissionMatrix.CONFIG_MANAGE, access = RequirePerm.Access.READ)
    @GetMapping("/admin/files/governance")
    public ApiResponse<Map<String, Object>> governance(
            @RequestParam(required = false, defaultValue = "30") int olderThanDays) {
        return ApiResponse.ok(fileGovernanceService.report(olderThanDays));
    }
}
