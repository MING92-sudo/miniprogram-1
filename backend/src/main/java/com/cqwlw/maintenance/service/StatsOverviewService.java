package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.Fault;
import com.cqwlw.maintenance.entity.MaintainRecord;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.MaintainRecordMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 统计报表聚合：窗口 90 天，按登录人数据范围过滤。 */
@Service
public class StatsOverviewService {

    static final int WINDOW_DAYS = 90;

    private final EmployeeScopeService scopeService;
    private final MaintainRecordMapper recordMapper;
    private final FaultMapper faultMapper;
    private final MaintenanceContractMapper contractMapper;
    private final DirectoryService directoryService;

    public StatsOverviewService(EmployeeScopeService scopeService,
                                MaintainRecordMapper recordMapper,
                                FaultMapper faultMapper,
                                MaintenanceContractMapper contractMapper,
                                DirectoryService directoryService) {
        this.scopeService = scopeService;
        this.recordMapper = recordMapper;
        this.faultMapper = faultMapper;
        this.contractMapper = contractMapper;
        this.directoryService = directoryService;
    }

    public Map<String, Object> overview(String empId) {
        Employee emp = scopeService.require(empId);
        Set<String> ids = scopeService.visibleReadPlatformIds(emp);
        boolean noScope = ids != null && ids.isEmpty();
        LocalDateTime since = TimeUtil.now().minusDays(WINDOW_DAYS);

        long total = 0;
        long pass = 0;
        long dual = 0;
        if (!noScope) {
            Map<String, Object> agg = recordMapper.aggregateWindow(since, ids);
            if (agg != null) {
                total = num(agg.get("totalCount"));
                pass = num(agg.get("passCount"));
                dual = num(agg.get("dualCount"));
            }
        }

        long pending = noScope ? 0L : count(recordMapper.selectCount(pendingWrapper(ids)));

        List<Fault> faultRows = faultMapper.selectList(directoryService.scopedFaultQuery(emp)
                .ge(Fault::getCreatedAt, since)
                .ne(Fault::getStatus, "CANCELLED")
                .isNotNull(Fault::getDeadline));
        long eligible = 0;
        long met = 0;
        LocalDateTime now = TimeUtil.now();
        for (Fault f : faultRows == null ? List.<Fault>of() : faultRows) {
            if (f == null || f.deadline == null || "CANCELLED".equals(f.status)) {
                continue;
            }
            eligible++;
            if ("CLOSED".equals(f.status)) {
                if (f.finishedAt != null && !f.finishedAt.isAfter(f.deadline)) {
                    met++;
                }
            } else if (!f.deadline.isBefore(now)) {
                met++;
            }
        }

        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        LambdaQueryWrapper<MaintenanceContract> contractScope = new LambdaQueryWrapper<MaintenanceContract>()
                .eq(MaintenanceContract::getStatus, "ACTIVE")
                .gt(MaintenanceContract::getEndDate, today)
                .le(MaintenanceContract::getEndDate, today.plusDays(WINDOW_DAYS));
        List<Elevator> visibleElevators = scopeService.visibleElevators(emp);
        Long expiring;
        if (visibleElevators == null) {
            expiring = contractMapper.selectCount(contractScope);
        } else {
            Set<String> projectIds = visibleElevators.stream()
                    .map(e -> e.projectId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            expiring = projectIds.isEmpty()
                    ? 0L
                    : contractMapper.selectCount(contractScope.in(MaintenanceContract::getProjectId, projectIds));
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("statsWindowDays", WINDOW_DAYS);
        out.put("passRate", rate(pass, total));
        out.put("dualSignRate", rate(dual, total));
        out.put("pendingReview", pending);
        out.put("slaRate", rate(met, eligible));
        out.put("expiringContracts", expiring == null ? 0L : expiring);
        return out;
    }

    private LambdaQueryWrapper<MaintainRecord> pendingWrapper(Set<String> ids) {
        LambdaQueryWrapper<MaintainRecord> w = new LambdaQueryWrapper<MaintainRecord>()
                .eq(MaintainRecord::getLifecycleStatus, "PENDING_REVIEW");
        if (ids != null) {
            w.and(x -> x.in(MaintainRecord::getWorkerPlatformId, ids)
                    .or().in(MaintainRecord::getAssistantPlatformId, ids));
        }
        return w;
    }

    private static Double rate(long value, long total) {
        return total == 0 ? null : Math.round(value * 1000.0 / total) / 10.0;
    }

    private static long count(Long value) {
        return value == null ? 0L : value;
    }

    private static long num(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }
}
