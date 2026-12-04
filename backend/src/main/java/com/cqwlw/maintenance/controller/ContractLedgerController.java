package com.cqwlw.maintenance.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.auth.MultiRoleGate;
import com.cqwlw.maintenance.auth.PermissionMatrix;
import com.cqwlw.maintenance.auth.RequirePerm;
import com.cqwlw.maintenance.common.ApiResponse;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.service.ContractService;
import com.cqwlw.maintenance.util.AmountMask;
import com.cqwlw.maintenance.util.TimeUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 维保主管仅期与台量（金额掩码）； */
@RestController
public class ContractLedgerController {

    private final MaintenanceContractMapper contractMapper;
    private final com.cqwlw.maintenance.mapper.ContractElevatorMapper contractElevatorMapper;

    public ContractLedgerController(MaintenanceContractMapper contractMapper,
                                    com.cqwlw.maintenance.mapper.ContractElevatorMapper contractElevatorMapper) {
        this.contractMapper = contractMapper;
        this.contractElevatorMapper = contractElevatorMapper;
    }

    /** 项目名解析沿用 setter 注入，保持既有 2 参构造器不变。 */
    private BizProjectMapper projectMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setProjectMapper(BizProjectMapper projectMapper) {
        this.projectMapper = projectMapper;
    }

    @RequirePerm(value = PermissionMatrix.CONTRACT_VIEW, access = RequirePerm.Access.READ)
    @GetMapping("/contracts-ledger")
    public ApiResponse<List<Map<String, Object>>> list(HttpServletRequest req) {
        boolean full = AmountMask.full(MultiRoleGate.roles(req));
        List<MaintenanceContract> contracts = contractMapper.selectList(
                new LambdaQueryWrapper<MaintenanceContract>().orderByDesc(MaintenanceContract::getEndDate));
        Map<String, String> projectNames = new HashMap<>();
        if (projectMapper != null) {
            List<String> projectIds = contracts.stream().map(c -> c.projectId)
                    .filter(Objects::nonNull).distinct().toList();
            if (!projectIds.isEmpty()) {
                for (BizProject p : projectMapper.selectBatchIds(projectIds)) {
                    projectNames.put(p.id, p.name == null ? "" : p.name);
                }
            }
        }
        // 台量按 contract_elevator 关联一次性聚合，避免逐行 count
        Map<String, Long> unitsByContract = new java.util.HashMap<>();
        for (com.cqwlw.maintenance.entity.ContractElevator ce : contractElevatorMapper.selectList(null)) {
            unitsByContract.merge(ce.contractId, 1L, Long::sum);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (MaintenanceContract c : contracts) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.id);
            row.put("contractNo", c.contractNo);
            row.put("projectId", c.projectId);
            row.put("projectName", c.projectId == null ? "" : projectNames.getOrDefault(c.projectId, ""));
            row.put("useUnitId", c.useUnitId);
            row.put("startDate", String.valueOf(c.startDate));
            row.put("endDate", String.valueOf(c.endDate));
            row.put("cycle", c.startDate + " ~ " + c.endDate);
            row.put("units", unitsByContract.getOrDefault(c.id, 0L));
            row.put("status", ContractService.derivedStatus(c.status, c.endDate,
                    LocalDate.now(TimeUtil.ZONE)));
            row.put("amount", c.amount);
            row.put("terminateDate", c.terminateDate);
            row.put("remark", c.remark);
            AmountMask.mask(row, full, "amount");
            out.add(row);
        }
        return ApiResponse.ok(out);
    }
}
