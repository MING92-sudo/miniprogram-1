package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.AuthInterceptor;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.Fault;
import com.cqwlw.maintenance.entity.MaintainRecord;
import com.cqwlw.maintenance.service.WorkDomainService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class WorkDomainController {

    private final WorkDomainService service;

    public WorkDomainController(WorkDomainService service) {
        this.service = service;
    }

    private static String actor(HttpServletRequest req) {
        return String.valueOf(req.getAttribute(AuthInterceptor.ATTR_EMP_ID));
    }

    @RequirePerm(value = PermissionMatrix.RECORD_AMEND, access = RequirePerm.Access.WRITE)
    @PostMapping("/records/{id}/amend")
    public ApiResponse<MaintainRecord> amend(@PathVariable String id, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        return ApiResponse.ok(service.amend(id, body, actor(req)));
    }

    @RequirePerm(value = PermissionMatrix.ORDER_CREATE_PROXY, access = RequirePerm.Access.WRITE)
    @PostMapping("/faults/{id}/proxy")
    public ApiResponse<Fault> proxy(@PathVariable String id, @RequestBody Map<String, Object> body, HttpServletRequest req) {
        return ApiResponse.ok(service.proxyRepair(id, body, actor(req)));
    }
}
