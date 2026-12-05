package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.PermissionService;
import com.cqwlw.maintenance.auth.RoleCatalog;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 收费账本的数据范围；null 表示不限，空集表示无权可见。 */
@Service
public class BillingScopeService {

    private final EmployeeScopeService scopeService;
    private final ElevatorMapper elevatorMapper;
    private final MaintenanceContractMapper contractMapper;
    private final BizProjectMapper projectMapper;
    private PermissionService permissionService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPermissionService(PermissionService permissionService) {
        this.permissionService = permissionService;
    }

    public BillingScopeService(EmployeeScopeService scopeService, ElevatorMapper elevatorMapper,
                               MaintenanceContractMapper contractMapper, BizProjectMapper projectMapper) {
        this.scopeService = scopeService;
        this.elevatorMapper = elevatorMapper;
        this.contractMapper = contractMapper;
        this.projectMapper = projectMapper;
    }

    public Set<String> visibleContractIds(String empId, Set<String> roles) {
        boolean restricted = false;
        if (roles != null) {
            for (String raw : roles) {
                String role = RoleCatalog.canonical(raw);
                if (role == null) {
                    continue;
                }
                PermissionMatrix.TriState state = permissionService == null
                        ? PermissionMatrix.TriState.DENY
                        : permissionService.state(role, PermissionMatrix.CONTRACT_BILLING_VIEW);
                if (state == PermissionMatrix.TriState.Y) {
                    return null;
                }
                if (state == PermissionMatrix.TriState.C) {
                    restricted = true;
                }
            }
        }
        if (!restricted) {
            return Set.of();
        }

        Employee employee = scopeService.require(empId);
        Set<String> platformIds = scopeService.visibleReadPlatformIds(employee);
        if (platformIds == null) {
            return null;
        }
        if (platformIds.isEmpty()) {
            return Set.of();
        }
        List<Elevator> elevators = elevatorMapper.selectList(new LambdaQueryWrapper<Elevator>()
                .in(Elevator::getWorkerPlatformId, platformIds)
                .or().in(Elevator::getAssistantPlatformId, platformIds));
        if (elevators == null || elevators.isEmpty()) {
            return Set.of();
        }

        Map<String, String> projectIdByName = new HashMap<>();
        List<BizProject> projects = projectMapper.selectList(null);
        if (projects != null) {
            for (BizProject p : projects) {
                projectIdByName.put(p.name, p.id);
            }
        }
        Set<String> projectIds = new HashSet<>();
        for (Elevator el : elevators) {
            if (el.projectId != null && !el.projectId.isBlank()) {
                projectIds.add(el.projectId);
            } else if (el.projectName != null && projectIdByName.containsKey(el.projectName)) {
                projectIds.add(projectIdByName.get(el.projectName));
            }
        }
        if (projectIds.isEmpty()) {
            return Set.of();
        }
        List<MaintenanceContract> contracts = contractMapper.selectList(new LambdaQueryWrapper<MaintenanceContract>()
                .in(MaintenanceContract::getProjectId, projectIds));
        Set<String> out = new HashSet<>();
        if (contracts != null) {
            for (MaintenanceContract c : contracts) {
                out.add(c.id);
            }
        }
        return out;
    }
}
