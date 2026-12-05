package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.auth.RoleCatalog;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.MaintainRecord;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class EmployeeScopeService {

    /** 仅维保单位管理角色不限班组； */
    private static final Set<String> PRIVILEGED = Set.of("PLATFORM_ADMIN");
    /** 范围由部门谓词兜底） */
    private static final Set<String> DEPT_WIDE = Set.of("MAINT_QUALITY", "MAINT_MGR");
    private static final Set<String> NO_FIELD_ROLES = Set.of(
            "INST_MGR", "INST_PM", "INST_CLERK", "INSTALLER", "MAINT_BIZ");
    /** 班组读域；LEADER 只读，MAINT_SUP 保留既有写范围。 */
    private static final Set<String> TEAM_READERS = Set.of("MAINT_SUP", "LEADER");

    private final EmployeeMapper employeeMapper;
    private EmployeeRegionService employeeRegionService;
    private ElevatorMapper elevatorMapper;

    public EmployeeScopeService(EmployeeMapper employeeMapper) {
        this.employeeMapper = employeeMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEmployeeRegionService(EmployeeRegionService employeeRegionService) {
        this.employeeRegionService = employeeRegionService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setElevatorMapper(ElevatorMapper elevatorMapper) {
        this.elevatorMapper = elevatorMapper;
    }

    public Employee require(String empId) {
        Employee e = empId == null || empId.isEmpty() ? null : employeeMapper.selectById(empId);
        if (e == null) {
            throw new BizException(401, "登录已过期，请重新登录");
        }
        if (employeeRegionService != null) {
            employeeRegionService.hydrate(e);
        }
        return e;
    }

    /** 与 {@link #visibleWorkerPlatformIds} 的区别只有一条：本人所在区域的同区人员也计入。 */
    public Set<String> visibleReadPlatformIds(Employee e) {
        String role = RoleCatalog.canonical(e.role);
        if (PRIVILEGED.contains(role) || DEPT_WIDE.contains(role)) {
            return null;
        }
        if (NO_FIELD_ROLES.contains(role)) {
            return Set.of();
        }
        Set<String> ids = new HashSet<>();
        List<String> regions = EmployeeRegions.of(e);
        if (!regions.isEmpty()) {
            List<Employee> peers = employeeRegionService != null
                    ? employeesInRegions(regions)
                    : employeesInRegion(e.regionId);
            for (Employee m : peers == null ? List.<Employee>of() : peers) {
                if (m.platformId != null && !m.platformId.isBlank()) {
                    ids.add(m.platformId);
                }
            }
        }
        if (TEAM_READERS.contains(role)) {
            for (Employee m : sameGroup(e)) {
                if (m.platformId != null && !m.platformId.isBlank()) {
                    ids.add(m.platformId);
                }
            }
        }
        if (e.platformId != null && !e.platformId.isBlank()) {
            ids.add(e.platformId);
        }
        return ids;
    }

    /** 可见电梯（区域口径，与 MaintenanceCalendarService.scopedElevators 同款）：null=不限（特权/部门宽口径/无区域），空表=无可见电梯。 */
    public List<Elevator> visibleElevators(Employee e) {
        String role = RoleCatalog.canonical(e.role);
        if (PRIVILEGED.contains(role) || DEPT_WIDE.contains(role)) {
            return null;
        }
        List<String> mine = EmployeeRegions.of(e);
        if (mine.isEmpty()) {
            return null;
        }
        if (elevatorMapper == null) {
            return List.of();
        }
        List<Elevator> all = elevatorMapper.selectList(new LambdaQueryWrapper<Elevator>());
        return all == null ? List.of() : all.stream()
                .filter(el -> !"INACTIVE".equals(el.status))
                .filter(el -> el.regionId == null || el.regionId.isBlank() || mine.contains(el.regionId))
                .toList();
    }

    /** 管理端记录详情/PDF 与列表共用同一读谓词：主维保或配合人任一命中即可。 */
    public boolean canReadRecord(Employee e, MaintainRecord r) {
        Set<String> ids = visibleReadPlatformIds(e);
        if (ids == null) {
            return r != null;
        }
        return r != null
                && ((r.workerPlatformId != null && ids.contains(r.workerPlatformId))
                || (r.assistantPlatformId != null && ids.contains(r.assistantPlatformId)));
    }

    private List<Employee> employeesInRegion(String regionId) {
        if (regionId == null || regionId.isBlank()) {
            return List.of();
        }
        return employeeMapper.selectList(new LambdaQueryWrapper<Employee>()
                .eq(Employee::getRegionId, regionId));
    }

    private List<Employee> employeesInRegions(List<String> regions) {
        List<String> employeeIds = employeeRegionService.employeeIdsInRegions(regions);
        if (employeeIds == null || employeeIds.isEmpty()) {
            return List.of();
        }
        return employeeMapper.selectList(new LambdaQueryWrapper<Employee>()
                .in(Employee::getId, employeeIds));
    }

    /** **写权限专用**：签到/清单/签退/签字共用此谓词，不得扩到区域——否则等于代签到（AGENTS §3.1 Blocker）。 */
    public Set<String> visibleWorkerPlatformIds(Employee e) {
        String role = RoleCatalog.canonical(e.role);
        if (PRIVILEGED.contains(role)) {
            return null;
        }
        if ("LEADER".equals(role)) {
            return Set.of();
        }
        if (TEAM_READERS.contains(role)) {
            Set<String> ids = new HashSet<>();
            for (Employee m : sameGroup(e)) {
                if (m.platformId != null && !m.platformId.isBlank()) {
                    ids.add(m.platformId);
                }
            }
            return ids;
        }
        return e.platformId == null || e.platformId.isBlank() ? Set.of() : Set.of(e.platformId);
    }

    /** 可见急修单的登记人 empId 集合；privileged 返回 null 表示不限。 */
    public Set<String> visibleCreatorIds(Employee e) {
        String role = RoleCatalog.canonical(e.role);
        if (PRIVILEGED.contains(role)) {
            return null;
        }
        if (TEAM_READERS.contains(role)) {
            Set<String> ids = new HashSet<>();
            for (Employee m : sameGroup(e)) {
                ids.add(m.id);
            }
            return ids;
        }
        return Set.of(e.id);
    }

    private java.util.List<Employee> sameGroup(Employee e) {
        if (e.groupName == null || e.groupName.isBlank()) {
            return java.util.List.of(e);
        }
        return employeeMapper.selectList(new LambdaQueryWrapper<Employee>()
                .eq(Employee::getGroupName, e.groupName));
    }
}
