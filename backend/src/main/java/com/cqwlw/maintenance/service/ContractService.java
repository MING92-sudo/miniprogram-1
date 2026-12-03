package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractElevator;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractElevatorMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ContractService {

    private final MaintenanceContractMapper contractMapper;
    private final ContractElevatorMapper contractElevatorMapper;
    /** 列表页使用单位名称解析（setter 注入保持既有构造器签名；缺失时留空） */
    private com.cqwlw.maintenance.mapper.UseUnitMapper useUnitMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setUseUnitMapper(com.cqwlw.maintenance.mapper.UseUnitMapper useUnitMapper) {
        this.useUnitMapper = useUnitMapper;
    }

    /** 项目/电梯映射沿用 setter 注入，保持既有 2 参构造器不变。 */
    private BizProjectMapper projectMapper;
    private ElevatorMapper elevatorMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setProjectMapper(BizProjectMapper projectMapper) {
        this.projectMapper = projectMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setElevatorMapper(ElevatorMapper elevatorMapper) {
        this.elevatorMapper = elevatorMapper;
    }

    public ContractService(MaintenanceContractMapper contractMapper,
                           ContractElevatorMapper contractElevatorMapper) {
        this.contractMapper = contractMapper;
        this.contractElevatorMapper = contractElevatorMapper;
    }

    public List<MaintenanceContract> list() {
        return contractMapper.selectList(new LambdaQueryWrapper<MaintenanceContract>()
                .orderByDesc(MaintenanceContract::getStartDate).orderByDesc(MaintenanceContract::getId));
    }

    /** 小程序合同台账行：实体字段 + 项目/使用单位名称解析（各一次批量取） */
    public List<Map<String, Object>> listView() {
        List<MaintenanceContract> contracts = list();
        Map<String, String> unitNames = new HashMap<>();
        if (useUnitMapper != null) {
            for (com.cqwlw.maintenance.entity.UseUnit u : useUnitMapper.selectList(null)) {
                unitNames.put(u.id, u.unitName == null ? "" : u.unitName);
            }
        }
        List<String> projectIds = contracts.stream().map(c -> c.projectId)
                .filter(Objects::nonNull).distinct().toList();
        Map<String, String> projectNames = projectNames(projectIds);
        List<Map<String, Object>> out = new ArrayList<>();
        for (MaintenanceContract c : contracts) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", c.id);
            row.put("contractNo", c.contractNo);
            row.put("projectId", c.projectId);
            row.put("projectName", c.projectId == null ? "" : projectNames.getOrDefault(c.projectId, ""));
            row.put("useUnitId", c.useUnitId);
            row.put("useUnitName", c.useUnitId == null ? "" : unitNames.getOrDefault(c.useUnitId, ""));
            row.put("startDate", String.valueOf(c.startDate));
            row.put("endDate", String.valueOf(c.endDate));
            row.put("status", c.status);
            row.put("amount", c.amount);
            out.add(row);
        }
        return out;
    }

    public MaintenanceContract get(String id) {
        MaintenanceContract c = contractMapper.selectById(id);
        if (c == null) {
            throw new BizException(1404, "合同不存在");
        }
        return c;
    }

    /** 合同详情：在台账行基础上补项目名与覆盖电梯 */
    public Map<String, Object> getView(String id) {
        MaintenanceContract c = get(id);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", c.id);
        row.put("contractNo", c.contractNo);
        row.put("projectId", c.projectId);
        row.put("projectName", c.projectId == null ? "" : projectNames(List.of(c.projectId))
                .getOrDefault(c.projectId, ""));
        row.put("useUnitId", c.useUnitId);
        row.put("startDate", String.valueOf(c.startDate));
        row.put("endDate", String.valueOf(c.endDate));
        row.put("status", c.status);
        row.put("amount", c.amount);
        row.put("elevators", linkedElevatorIds(c.id));
        return row;
    }

    @Transactional(rollbackFor = Exception.class)
    public MaintenanceContract create(Map<String, Object> body) {
        String contractNo = str(body, "contractNo");
        if (contractNo == null || contractNo.isBlank()) {
            throw new BizException(422, "合同号不能为空");
        }
        String projectId = str(body, "projectId");
        if (projectId == null || projectId.isBlank()) {
            throw new BizException(422, "请选择项目");
        }
        if (projectMapper == null) {
            throw new BizException(422, "项目信息不可用");
        }
        BizProject project = projectMapper.selectById(projectId.trim());
        if (project == null) {
            throw new BizException(422, "项目不存在");
        }
        if (project.name == null || project.name.isBlank()) {
            throw new BizException(422, "项目未配置名称");
        }
        if (project.useUnitId == null || project.useUnitId.isBlank()) {
            throw new BizException(422, "项目未绑定使用单位");
        }

        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        LocalDate startDate = date(body, "startDate", "合同起始日不能为空");
        LocalDate endDate = date(body, "endDate", "合同终止日不能为空");
        if (startDate.isAfter(today)) {
            throw new BizException(422, "合同起始日不能晚于建档日");
        }
        if (endDate.isBefore(startDate)) {
            throw new BizException(422, "合同终止日不能早于起始日");
        }

        BigDecimal amount = decimalOrNull(body == null ? null : body.get("amount"));
        if (amount == null) {
            throw new BizException(422, "合同金额不能为空");
        }
        if (amount.signum() < 0) {
            throw new BizException(422, "合同金额不能为负");
        }

        Long duplicate = contractMapper.selectCount(
                new LambdaQueryWrapper<MaintenanceContract>()
                        .eq(MaintenanceContract::getContractNo, contractNo.trim()));
        if (duplicate != null && duplicate > 0) {
            throw new BizException(422, "合同号已存在");
        }

        List<String> elevatorIds = strList(body, "elevatorIds");
        if (elevatorIds == null || elevatorIds.isEmpty()) {
            List<Elevator> projectElevators = elevatorMapper.selectList(new LambdaQueryWrapper<Elevator>()
                    .eq(Elevator::getProjectId, projectId.trim())
                    .or().isNull(Elevator::getProjectId).eq(Elevator::getProjectName, project.name));
            elevatorIds = projectElevators.stream().map(e -> e.id).distinct().toList();
        }
        requireProjectElevators(elevatorIds, project);

        Long active = contractMapper.selectCount(
                new LambdaQueryWrapper<MaintenanceContract>()
                        .eq(MaintenanceContract::getProjectId, projectId.trim())
                        .eq(MaintenanceContract::getStatus, "ACTIVE")
                        .ge(MaintenanceContract::getEndDate, today));
        if (active != null && active > 0) {
            throw new BizException(422, "项目已有生效合同");
        }

        MaintenanceContract c = new MaintenanceContract();
        c.id = Ids.next("ct");
        c.contractNo = contractNo.trim();
        c.projectId = projectId.trim();
        c.useUnitId = project.useUnitId.trim();
        c.startDate = startDate;
        c.endDate = endDate;
        c.status = "ACTIVE";
        c.amount = amount;
        try {
            contractMapper.insert(c);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new BizException(422, "合同号已存在");
        }
        project.contractId = c.id;
        project.contractEndDate = endDate.toString();
        projectMapper.updateById(project);

        if (elevatorIds != null) {
            for (String elevatorId : elevatorIds) {
                ContractElevator ce = new ContractElevator();
                ce.id = Ids.next("ce");
                ce.contractId = c.id;
                ce.elevatorId = elevatorId;
                contractElevatorMapper.insert(ce);
            }
        }
        return c;
    }

    public MaintenanceContract getActiveContractByElevator(String elevatorId) {
        List<ContractElevator> links = contractElevatorMapper.selectList(
                new LambdaQueryWrapper<ContractElevator>().eq(ContractElevator::getElevatorId, elevatorId));
        if (links == null || links.isEmpty()) {
            return null;
        }
        List<String> contractIds = links.stream().map(l -> l.contractId).distinct().toList();
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        List<MaintenanceContract> contracts = contractMapper.selectList(
                new LambdaQueryWrapper<MaintenanceContract>()
                        .in(MaintenanceContract::getId, contractIds)
                        .eq(MaintenanceContract::getStatus, "ACTIVE")
                        .le(MaintenanceContract::getStartDate, today)
                        .ge(MaintenanceContract::getEndDate, today)
                        .orderByDesc(MaintenanceContract::getStartDate));
        return contracts.isEmpty() ? null : contracts.get(0);
    }

    private Map<String, String> projectNames(List<String> ids) {
        Map<String, String> names = new HashMap<>();
        if (projectMapper == null || ids == null || ids.isEmpty()) {
            return names;
        }
        for (BizProject p : projectMapper.selectBatchIds(ids)) {
            names.put(p.id, p.name == null ? "" : p.name);
        }
        return names;
    }

    private List<String> linkedElevatorIds(String contractId) {
        List<ContractElevator> links = contractElevatorMapper.selectList(
                new LambdaQueryWrapper<ContractElevator>().eq(ContractElevator::getContractId, contractId));
        if (links == null) {
            return List.of();
        }
        return links.stream().map(l -> l.elevatorId).filter(Objects::nonNull).distinct().toList();
    }

    private void requireProjectElevators(List<String> elevatorIds, BizProject project) {
        if (elevatorIds == null || elevatorIds.isEmpty()) {
            return;
        }
        if (elevatorMapper == null) {
            throw new BizException(422, "无法校验电梯项目归属");
        }
        Map<String, Elevator> byId = new HashMap<>();
        List<Elevator> elevators = elevatorMapper.selectBatchIds(elevatorIds);
        if (elevators != null) {
            for (Elevator e : elevators) {
                byId.put(e.id, e);
            }
        }
        for (String id : new java.util.HashSet<>(elevatorIds)) {
            Elevator e = byId.get(id);
            if (e == null) {
                throw new BizException(422, "电梯不属于该项目");
            }
            if (e.projectId != null && !e.projectId.isBlank()) {
                if (!project.id.equals(e.projectId)) {
                    throw new BizException(422, "电梯不属于该项目");
                }
            } else if (!project.name.equals(e.projectName)) {
                throw new BizException(422, "电梯不属于该项目");
            }
        }
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static LocalDate date(Map<String, Object> body, String key, String missingMsg) {
        Object v = body == null ? null : body.get(key);
        if (v == null || String.valueOf(v).isBlank()) {
            throw new BizException(422, missingMsg);
        }
        try {
            return LocalDate.parse(String.valueOf(v).trim());
        } catch (DateTimeParseException e) {
            throw new BizException(422, "日期格式应为 yyyy-MM-dd");
        }
    }

    private static List<String> strList(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        if (v == null) {
            return null;
        }
        if (v instanceof List<?> list) {
            return list.stream().filter(Objects::nonNull).map(String::valueOf)
                    .filter(s -> !s.isBlank()).distinct().toList();
        }
        return List.of(String.valueOf(v));
    }

    private static BigDecimal decimalOrNull(Object o) {
        if (o == null) {
            return null;
        }
        if (o instanceof BigDecimal b) {
            return b;
        }
        try {
            return new BigDecimal(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            throw new BizException(422, "金额必须为数字");
        }
    }
}
