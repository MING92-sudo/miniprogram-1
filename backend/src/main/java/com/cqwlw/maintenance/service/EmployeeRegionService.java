package com.cqwlw.maintenance.service;

import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.EmployeeRegion;
import com.cqwlw.maintenance.mapper.EmployeeRegionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class EmployeeRegionService {

    private final EmployeeRegionMapper mapper;

    public EmployeeRegionService(EmployeeRegionMapper mapper) {
        this.mapper = mapper;
    }

    public List<String> regionIdsOf(String employeeId) {
        if (employeeId == null || employeeId.isBlank()) {
            return List.of();
        }
        List<String> rows = mapper.selectRegionIds(employeeId);
        return rows == null ? List.of() : rows;
    }

    public Map<String, List<String>> byEmployeeIds(Collection<String> employeeIds) {
        List<String> ids = distinctNonBlank(employeeIds);
        if (ids.isEmpty()) {
            return Map.of();
        }
        List<EmployeeRegion> rows = mapper.selectByEmployeeIds(ids);
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String id : ids) {
            out.put(id, new ArrayList<>());
        }
        for (EmployeeRegion row : rows == null ? List.<EmployeeRegion>of() : rows) {
            if (row.employeeId != null && row.regionId != null) {
                out.computeIfAbsent(row.employeeId, k -> new ArrayList<>()).add(row.regionId);
            }
        }
        return out;
    }

    public void hydrate(Employee e) {
        if (e == null || e.regionIds != null) {
            return;
        }
        e.regionIds = new ArrayList<>(regionIdsOf(e.id));
    }

    public void hydrateAll(Collection<Employee> employees) {
        if (employees == null || employees.isEmpty()) {
            return;
        }
        List<Employee> pending = employees.stream()
                .filter(Objects::nonNull)
                .filter(e -> e.regionIds == null)
                .toList();
        if (pending.isEmpty()) {
            return;
        }
        Map<String, List<String>> regions = byEmployeeIds(pending.stream().map(e -> e.id).toList());
        for (Employee e : pending) {
            e.regionIds = new ArrayList<>(regions.getOrDefault(e.id, List.of()));
        }
    }

    public List<String> employeeIdsInRegions(Collection<String> regionIds) {
        List<String> ids = distinctNonBlank(regionIds);
        if (ids.isEmpty()) {
            return List.of();
        }
        List<String> rows = mapper.selectEmployeeIdsByRegions(ids);
        return rows == null ? List.of() : rows;
    }

    @Transactional
    public void replace(String employeeId, Collection<String> regionIds) {
        if (employeeId == null || employeeId.isBlank()) {
            return;
        }
        mapper.deleteByEmployee(employeeId);
        for (String regionId : distinctNonBlank(regionIds)) {
            mapper.insertIgnore(employeeId, regionId);
        }
    }

    public void addAll(String employeeId, Collection<String> regionIds) {
        if (employeeId == null || employeeId.isBlank()) {
            return;
        }
        for (String regionId : distinctNonBlank(regionIds)) {
            mapper.insertIgnore(employeeId, regionId);
        }
    }

    private static List<String> distinctNonBlank(Collection<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                out.add(value);
            }
        }
        return new ArrayList<>(out);
    }
}
