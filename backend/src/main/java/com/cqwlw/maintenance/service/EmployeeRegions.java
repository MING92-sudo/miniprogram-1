package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.entity.Employee;

import java.util.List;

public final class EmployeeRegions {

    private EmployeeRegions() {
    }

    /** null=未加载时回退旧单值列；空列表表示不限区域 */
    public static List<String> of(Employee e) {
        if (e == null) {
            return List.of();
        }
        if (e.regionIds != null) {
            return e.regionIds;
        }
        return e.regionId == null || e.regionId.isBlank() ? List.of() : List.of(e.regionId);
    }
}
