package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.auth.RoleCatalog;
import com.cqwlw.maintenance.entity.Company;
import com.cqwlw.maintenance.entity.ContractBillingPlan;
import com.cqwlw.maintenance.entity.ContractElevator;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.Fault;
import com.cqwlw.maintenance.entity.HandoverOrder;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.CompanyMapper;
import com.cqwlw.maintenance.mapper.ContractBillingPlanMapper;
import com.cqwlw.maintenance.mapper.ContractElevatorMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.HandoverOrderMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 上线/演示就绪检查：阻断项必须清零，告警项允许带病运行并引导补数据。 */
@Service
public class ReadinessService {

    private static final Set<String> MAINT_ROLES = Set.of(
            RoleCatalog.MAINT_TECH, RoleCatalog.LEADER, RoleCatalog.MAINT_SUP, RoleCatalog.MAINT_MGR);

    private final CompanyMapper companyMapper;
    private final EmployeeMapper employeeMapper;
    private final ElevatorMapper elevatorMapper;
    private final MaintenanceContractMapper contractMapper;
    private final ContractElevatorMapper contractElevatorMapper;
    private final ContractBillingPlanMapper billingPlanMapper;
    private final FaultMapper faultMapper;
    private final HandoverOrderMapper handoverOrderMapper;

    public ReadinessService(CompanyMapper companyMapper, EmployeeMapper employeeMapper,
                            ElevatorMapper elevatorMapper, MaintenanceContractMapper contractMapper,
                            ContractElevatorMapper contractElevatorMapper,
                            ContractBillingPlanMapper billingPlanMapper, FaultMapper faultMapper,
                            HandoverOrderMapper handoverOrderMapper) {
        this.companyMapper = companyMapper;
        this.employeeMapper = employeeMapper;
        this.elevatorMapper = elevatorMapper;
        this.contractMapper = contractMapper;
        this.contractElevatorMapper = contractElevatorMapper;
        this.billingPlanMapper = billingPlanMapper;
        this.faultMapper = faultMapper;
        this.handoverOrderMapper = handoverOrderMapper;
    }

    private EmployeeRegionService employeeRegionService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEmployeeRegionService(EmployeeRegionService employeeRegionService) {
        this.employeeRegionService = employeeRegionService;
    }

    public Map<String, Object> overview() {
        List<Map<String, Object>> blockers = new ArrayList<>();
        List<Map<String, Object>> warnings = new ArrayList<>();

        Long companies = companyMapper.selectCount(new LambdaQueryWrapper<Company>());
        if (companies == null || companies == 0) {
            blockers.add(item("COMPANY_MISSING", "维保单位档案未建立", 1, "/company"));
        }

        List<Employee> employees = employeeMapper.selectList(new LambdaQueryWrapper<>());
        if (employeeRegionService != null) {
            employeeRegionService.hydrateAll(employees);
        }
        List<Employee> maint = employees.stream()
                .filter(e -> !Boolean.FALSE.equals(e.enabled))
                .filter(e -> MAINT_ROLES.contains(RoleCatalog.canonical(e.role)))
                .toList();
        long noSig = maint.stream().filter(e -> blank(e.signatureFileId)).count();
        long noPid = maint.stream().filter(e -> blank(e.platformId)).count();
        if (noSig > 0) {
            blockers.add(item("EMPLOYEE_SIGNATURE_MISSING", "维保人员未登记电子签名", noSig, "/users"));
        }
        if (noPid > 0) {
            blockers.add(item("EMPLOYEE_PLATFORM_ID_MISSING", "维保人员未同步平台人员 ID", noPid, "/users"));
        }

        List<Elevator> elevators = elevatorMapper.selectList(new LambdaQueryWrapper<>());
        long elNoRegion = elevators.stream().filter(e -> !"INACTIVE".equals(e.status))
                .filter(e -> blank(e.regionId)).count();
        long elNoUnit = elevators.stream().filter(e -> blank(e.useUnitId)).count();
        long elNoProject = elevators.stream().filter(e -> blank(e.projectId)).count();
        if (elNoRegion > 0) {
            warnings.add(item("ELEVATOR_REGION_MISSING", "电梯未配置区域（不会自动派单）", elNoRegion, "/elevators"));
        }
        if (elNoUnit > 0) {
            warnings.add(item("ELEVATOR_USE_UNIT_MISSING", "电梯未挂使用单位", elNoUnit, "/elevators"));
        }
        if (elNoProject > 0) {
            warnings.add(item("ELEVATOR_PROJECT_MISSING", "电梯未挂项目", elNoProject, "/elevators"));
        }

        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        List<MaintenanceContract> active = contractMapper.selectList(new LambdaQueryWrapper<MaintenanceContract>()
                .eq(MaintenanceContract::getStatus, "ACTIVE")
                .ge(MaintenanceContract::getEndDate, today));
        long noProject = active.stream().filter(c -> blank(c.projectId)).count();
        long noCoverage = 0;
        long noPlan = 0;
        for (MaintenanceContract c : active) {
            Long links = contractElevatorMapper.selectCount(new LambdaQueryWrapper<ContractElevator>()
                    .eq(ContractElevator::getContractId, c.id));
            if (links == null || links == 0) {
                noCoverage++;
            }
            Long plans = billingPlanMapper.selectCount(new LambdaQueryWrapper<ContractBillingPlan>()
                    .eq(ContractBillingPlan::getContractId, c.id));
            if (plans == null || plans == 0) {
                noPlan++;
            }
        }
        if (noProject > 0) {
            warnings.add(item("CONTRACT_PROJECT_MISSING", "生效合同未挂项目", noProject, "/projects"));
        }
        if (noCoverage > 0) {
            warnings.add(item("CONTRACT_ELEVATOR_MISSING", "生效合同未覆盖电梯", noCoverage, "/projects"));
        }
        if (noPlan > 0) {
            warnings.add(item("CONTRACT_BILLING_PLAN_MISSING", "生效合同未生成应收计划", noPlan, "/billing"));
        }

        Long faultNoDeadline = faultMapper.selectCount(new LambdaQueryWrapper<Fault>()
                .notIn(Fault::getStatus, List.of("CLOSED", "CANCELLED"))
                .isNull(Fault::getDeadline));
        if (faultNoDeadline != null && faultNoDeadline > 0) {
            warnings.add(item("FAULT_SLA_MISSING", "未闭环急修单缺少 SLA 期限", faultNoDeadline, "/dispatch"));
        }

        LocalDateTime staleBefore = TimeUtil.now().minusDays(7);
        Long staleHandovers = handoverOrderMapper.selectCount(new LambdaQueryWrapper<HandoverOrder>()
                .notIn(HandoverOrder::getStatus, List.of("ARCHIVED", "VOIDED"))
                .lt(HandoverOrder::getCreatedAt, staleBefore));
        if (staleHandovers != null && staleHandovers > 0) {
            warnings.add(item("HANDOVER_STALE", "移交单停留超过 7 天", staleHandovers, "/handovers"));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ready", blockers.isEmpty());
        out.put("blockers", blockers);
        out.put("warnings", warnings);
        out.put("generatedAt", TimeUtil.format(TimeUtil.now()));
        return out;
    }

    private static Map<String, Object> item(String code, String message, long count, String link) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("message", message);
        m.put("count", count);
        m.put("link", link);
        return m;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
