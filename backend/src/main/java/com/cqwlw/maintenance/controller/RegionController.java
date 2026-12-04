package com.cqwlw.maintenance.controller;

import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.Region;
import com.cqwlw.maintenance.service.RegionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 全部端点仅管理员（ADMIN/SYS_ADMIN）可用，非管理员 403、无副作用。 */
@RestController
@RequirePerm(PermissionMatrix.REGION_VIEW)
public class RegionController {

    private final RegionService regionService;

    public RegionController(RegionService regionService) {
        this.regionService = regionService;
    }

    @GetMapping("/regions")
    public ApiResponse<List<Region>> list(HttpServletRequest request) {
        return ApiResponse.ok(regionService.list());
    }

    @RequirePerm(PermissionMatrix.REGION_WRITE_NEW)
    @PostMapping("/regions")
    public ApiResponse<Region> create(@RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        return ApiResponse.ok(regionService.create(body));
    }

    @RequirePerm(PermissionMatrix.REGION_WRITE_NEW)
    @PutMapping("/regions/{id}")
    public ApiResponse<Region> update(@PathVariable String id,
                                      @RequestBody(required = false) Map<String, Object> body,
                                      HttpServletRequest request) {
        return ApiResponse.ok(regionService.update(id, body));
    }

    @RequirePerm(PermissionMatrix.REGION_WRITE_NEW)
    @DeleteMapping("/regions/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable String id, HttpServletRequest request) {
        regionService.delete(id);
        return ApiResponse.ok(Map.of("ok", true));
    }

    @RequirePerm(PermissionMatrix.REGION_WRITE_NEW)
    @PutMapping("/elevators/{id}/region")
    public ApiResponse<Map<String, Object>> assignElevatorRegion(@PathVariable String id,
                                                                 @RequestBody(required = false) Map<String, Object> body,
                                                                 HttpServletRequest request) {
        regionService.assignElevatorRegion(id, str(body, "regionId"));
        return ApiResponse.ok(Map.of("ok", true));
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
