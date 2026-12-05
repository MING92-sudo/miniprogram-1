package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractBillingPlan;
import com.cqwlw.maintenance.entity.ContractElevator;
import com.cqwlw.maintenance.entity.ContractReceiptApply;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.entity.SysAuditLog;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractBillingPlanMapper;
import com.cqwlw.maintenance.mapper.ContractBillingReminderMapper;
import com.cqwlw.maintenance.mapper.ContractElevatorMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptApplyMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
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

    private LedgerService ledgerService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setLedgerService(LedgerService ledgerService) {
        this.ledgerService = ledgerService;
    }

    private ContractReceiptApplyMapper applyMapper;
    private ContractBillingPlanMapper planMapper;
    private ContractBillingReminderMapper reminderMapper;
    private AuditLogService auditLogService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setApplyMapper(ContractReceiptApplyMapper applyMapper) {
        this.applyMapper = applyMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setPlanMapper(ContractBillingPlanMapper planMapper) {
        this.planMapper = planMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReminderMapper(ContractBillingReminderMapper reminderMapper) {
        this.reminderMapper = reminderMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAuditLogService(AuditLogService auditLogService) {
        this.auditLogService = auditLogService;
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
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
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
            row.put("status", derivedStatus(c.status, c.endDate, today));
            row.put("amount", c.amount);
            row.put("terminateDate", c.terminateDate);
            row.put("remark", c.remark);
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
        row.put("status", derivedStatus(c.status, c.endDate, LocalDate.now(TimeUtil.ZONE)));
        row.put("amount", c.amount);
        row.put("terminateDate", c.terminateDate);
        row.put("remark", c.remark);
        row.put("elevators", linkedElevatorIds(c.id));
        return row;
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public MaintenanceContract create(Map<String, Object> body) {
        String projectId = str(body, "projectId");
        boolean projectIdFromBody = projectId != null && !projectId.isBlank();
        BizProject project;
        if (projectIdFromBody) {
            if (projectMapper == null) {
                throw new BizException(422, "项目信息不可用");
            }
            project = projectMapper.selectById(projectId.trim());
            if (project == null) {
                throw new BizException(422, "项目不存在");
            }
            if (project.name == null || project.name.isBlank()) {
                throw new BizException(422, "项目未配置名称");
            }
            if (project.useUnitId == null || project.useUnitId.isBlank()) {
                throw new BizException(422, "项目未绑定使用单位");
            }
            // 按项目行串行化：并发建档/续签时“无生效合同”检查与插入之间不能有窗口
            BizProject locked = lockProject(project.id);
            if (locked != null) {
                project = locked;
            }
        } else {
            project = resolveProjectFromContractBody(body);
            projectId = project.id;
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
        if (amount.signum() <= 0) {
            throw new BizException(422, "合同金额必须大于 0");
        }

        List<String> elevatorIds = strList(body, "elevatorIds");
        if (elevatorIds != null && !elevatorIds.isEmpty()) {
            elevatorIds = elevatorIds.stream().distinct().toList();
        } else {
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
                        .ge(MaintenanceContract::getEndDate, today)
                        .last("FOR UPDATE"));
        if (active != null && active > 0) {
            throw new BizException(422, "项目已有生效合同");
        }
        if (projectIdFromBody) {
            // 新建项目路径已在建档前校验电梯占用；此处覆盖旧路径（已有项目 + 显式电梯）
            requireElevatorsNotInActiveContract(elevatorIds);
        }

        MaintenanceContract c = new MaintenanceContract();
        c.id = Ids.next("ct");
        c.projectId = projectId.trim();
        c.useUnitId = project.useUnitId.trim();
        c.startDate = startDate;
        c.endDate = endDate;
        c.status = "ACTIVE";
        c.amount = amount;
        insertWithGeneratedContractNo(c);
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
            backfillElevatorProject(elevatorIds, project);
        }
        return c;
    }

    /** 旧路径按项目名自动关联的电梯补回 project_id，保证台账过滤与权限反查按权威字段命中。 */
    private void backfillElevatorProject(List<String> elevatorIds, BizProject project) {
        if (elevatorMapper == null) {
            return;
        }
        for (String id : elevatorIds) {
            Elevator e = elevatorMapper.selectById(id);
            if (e == null || (e.projectId != null && !e.projectId.isBlank())) {
                continue;
            }
            e.projectId = project.id;
            if (e.projectName == null || e.projectName.isBlank()) {
                e.projectName = project.name;
            }
            elevatorMapper.updateById(e);
        }
    }

    /** 无 projectId 时由合同建档：每次新建独立项目（自动编号），同单位可有多个同名项目各自独立维保期。 */
    private BizProject resolveProjectFromContractBody(Map<String, Object> body) {
        if (projectMapper == null || elevatorMapper == null || ledgerService == null) {
            throw new BizException(422, "项目建档能力不可用");
        }
        String useUnitId = str(body, "useUnitId");
        if (useUnitId == null || useUnitId.isBlank()) {
            throw new BizException(422, "请选择使用单位");
        }
        List<String> elevatorIds = strList(body, "elevatorIds");
        if (elevatorIds == null || elevatorIds.isEmpty()) {
            throw new BizException(422, "请选择电梯");
        }
        String name = str(body, "name");
        if (name == null || name.isBlank()) {
            throw new BizException(422, "请填写项目名称");
        }
        name = name.trim();
        useUnitId = useUnitId.trim();
        requireElevatorsNotInActiveContract(elevatorIds);
        Map<String, Object> p = new HashMap<>();
        p.put("name", name);
        p.put("useUnitId", useUnitId);
        p.put("elevatorCount", elevatorIds.size());
        p.put("maintOrgId", str(body, "maintOrgId"));
        BizProject project = ledgerService.createProject(p, "contract:auto");
        bindElevatorsToProject(elevatorIds, project, useUnitId);
        Long count = elevatorMapper.selectCount(new LambdaQueryWrapper<Elevator>()
                .eq(Elevator::getProjectId, project.id));
        project.elevatorCount = count == null ? elevatorIds.size() : count.intValue();
        projectMapper.updateById(project);
        return project;
    }

    private void bindElevatorsToProject(List<String> elevatorIds, BizProject project, String useUnitId) {
        List<Elevator> elevators = elevatorMapper.selectBatchIds(elevatorIds);
        Map<String, Elevator> byId = new HashMap<>();
        if (elevators != null) {
            for (Elevator e : elevators) {
                byId.put(e.id, e);
            }
        }
        for (String id : new java.util.HashSet<>(elevatorIds)) {
            Elevator e = byId.get(id);
            if (e == null) {
                throw new BizException(422, "电梯不存在");
            }
            if (e.useUnitId != null && !e.useUnitId.isBlank() && !useUnitId.equals(e.useUnitId)) {
                throw new BizException(422, "电梯使用单位与所选不一致");
            }
            if (e.projectId != null && !e.projectId.isBlank() && !project.id.equals(e.projectId)) {
                throw new BizException(422, "电梯已归属其他项目");
            }
            e.projectId = project.id;
            if (e.projectName == null || e.projectName.isBlank()) {
                e.projectName = project.name;
            }
            if (e.useUnitId == null || e.useUnitId.isBlank()) {
                e.useUnitId = useUnitId;
            }
            elevatorMapper.updateById(e);
        }
    }

    /** 电梯已有生效合同时拒绝建档；两条建档路径共用，生效 = ACTIVE 且未到期。 */
    private void requireElevatorsNotInActiveContract(List<String> elevatorIds) {
        if (elevatorIds == null || elevatorIds.isEmpty()) {
            return;
        }
        List<ContractElevator> links = contractElevatorMapper.selectList(
                new LambdaQueryWrapper<ContractElevator>().in(ContractElevator::getElevatorId, elevatorIds));
        if (links == null || links.isEmpty()) {
            return;
        }
        List<String> contractIds = links.stream().map(l -> l.contractId)
                .filter(Objects::nonNull).distinct().toList();
        if (contractIds.isEmpty()) {
            return;
        }
        List<MaintenanceContract> contracts = contractMapper.selectBatchIds(contractIds);
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        Set<String> activeIds = new java.util.HashSet<>();
        if (contracts != null) {
            for (MaintenanceContract c : contracts) {
                if ("ACTIVE".equals(c.status) && c.endDate != null && !c.endDate.isBefore(today)) {
                    activeIds.add(c.id);
                }
            }
        }
        for (ContractElevator link : links) {
            if (activeIds.contains(link.contractId)) {
                throw new BizException(422, "电梯已有生效合同");
            }
        }
    }

    /** 存量合同补挂项目：项目/使用单位/其他生效合同校验后回写项目指针。 */
    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public MaintenanceContract attachProject(String id, String projectId, String operatorId) {
        MaintenanceContract c = get(id);
        if ("TERMINATED".equals(c.status)) {
            throw new BizException(422, "合同已终止，不能挂项目");
        }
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
        if (c.useUnitId != null && !c.useUnitId.isBlank()
                && !c.useUnitId.equals(project.useUnitId)) {
            throw new BizException(422, "合同使用单位与项目不一致");
        }
        BizProject locked = lockProject(project.id);
        if (locked != null) {
            project = locked;
        }
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        Long otherActive = contractMapper.selectCount(new LambdaQueryWrapper<MaintenanceContract>()
                .eq(MaintenanceContract::getProjectId, project.id)
                .eq(MaintenanceContract::getStatus, "ACTIVE")
                .ge(MaintenanceContract::getEndDate, today)
                .ne(MaintenanceContract::getId, id)
                .last("FOR UPDATE"));
        if (otherActive != null && otherActive > 0) {
            throw new BizException(422, "项目已有其他生效合同");
        }
        List<ContractElevator> links = contractElevatorMapper.selectList(
                new LambdaQueryWrapper<ContractElevator>().eq(ContractElevator::getContractId, id));
        List<String> elevatorIds = links == null ? List.of()
                : links.stream().map(l -> l.elevatorId).toList();
        requireProjectElevators(elevatorIds, project);

        c.projectId = project.id;
        c.updatedAt = TimeUtil.now();
        contractMapper.updateById(c);
        if (project.contractId == null || project.contractId.isBlank()) {
            project.contractId = c.id;
            project.contractEndDate = c.endDate == null ? null : c.endDate.toString();
            projectMapper.updateById(project);
        }
        audit(operatorId, "CONTRACT_ATTACH_PROJECT", id, "SUCCESS", "projectId:" + project.id);
        return c;
    }

    /** 存量合同覆盖电梯：先校验归属与生效合同占用，再整体替换关联。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> coverElevators(String id, List<String> elevatorIds, String operatorId) {
        MaintenanceContract c = get(id);
        if (c.projectId == null || c.projectId.isBlank()) {
            throw new BizException(422, "合同未挂项目，不能设置覆盖电梯");
        }
        BizProject project = projectMapper == null ? null : projectMapper.selectById(c.projectId);
        if (project == null) {
            throw new BizException(422, "项目不存在");
        }
        List<String> ids = elevatorIds == null ? List.of() : elevatorIds.stream()
                .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        requireProjectElevators(ids, project);
        requireElevatorsNotInOtherActiveContract(ids, id);

        contractElevatorMapper.delete(new LambdaQueryWrapper<ContractElevator>()
                .eq(ContractElevator::getContractId, id));
        List<ContractElevator> saved = new ArrayList<>();
        for (String elevatorId : ids) {
            ContractElevator link = new ContractElevator();
            link.id = Ids.next("ce");
            link.contractId = id;
            link.elevatorId = elevatorId;
            contractElevatorMapper.insert(link);
            saved.add(link);
        }
        backfillElevatorProject(ids, project);
        audit(operatorId, "CONTRACT_COVER_ELEVATORS", id, "SUCCESS", "elevators:" + ids);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contractId", id);
        out.put("elevators", saved);
        return out;
    }

    private void requireElevatorsNotInOtherActiveContract(List<String> elevatorIds, String ownContractId) {
        if (elevatorIds == null || elevatorIds.isEmpty()) {
            return;
        }
        List<ContractElevator> links = contractElevatorMapper.selectList(
                new LambdaQueryWrapper<ContractElevator>()
                        .in(ContractElevator::getElevatorId, elevatorIds)
                        .ne(ContractElevator::getContractId, ownContractId));
        if (links == null || links.isEmpty()) {
            return;
        }
        List<String> contractIds = links.stream().map(l -> l.contractId)
                .filter(Objects::nonNull).distinct().toList();
        if (contractIds.isEmpty()) {
            return;
        }
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        for (MaintenanceContract other : contractMapper.selectBatchIds(contractIds)) {
            if ("ACTIVE".equals(other.status) && other.endDate != null && !other.endDate.isBefore(today)) {
                throw new BizException(422, "电梯已有生效合同");
            }
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> update(String id, Map<String, Object> body, String operatorId) {
        MaintenanceContract c = get(id);
        if ("TERMINATED".equals(c.status)) {
            throw new BizException(422, "合同已终止，不能编辑");
        }
        Map<String, Object> b = body == null ? new HashMap<>() : body;
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        boolean expired = c.endDate != null && c.endDate.isBefore(today);

        String oldNo = c.contractNo;
        LocalDate oldStart = c.startDate;
        LocalDate oldEnd = c.endDate;
        BigDecimal oldAmount = c.amount;
        String oldRemark = c.remark;
        if (b.get("contractNo") != null) {
            String requested = String.valueOf(b.get("contractNo")).trim();
            if (!requested.isEmpty() && !requested.equals(c.contractNo)) {
                throw new BizException(422, "合同号由系统生成，不可修改");
            }
        }

        LocalDate newStart = b.get("startDate") == null
                ? c.startDate : date(b, "startDate", "合同起始日不能为空");
        LocalDate newEnd = b.get("endDate") == null
                ? c.endDate : date(b, "endDate", "合同终止日不能为空");
        if (newStart == null || newEnd == null) {
            throw new BizException(422, "合同起止日期不能为空");
        }
        if (newEnd.isBefore(newStart)) {
            throw new BizException(422, "合同终止日不能早于起始日");
        }
        if (!expired && b.get("startDate") != null && newStart.isAfter(today)) {
            throw new BizException(422, "合同起始日不能晚于建档日");
        }

        BigDecimal newAmount = c.amount;
        if (b.get("amount") != null) {
            newAmount = decimalOrNull(b.get("amount"));
            if (newAmount == null) {
                throw new BizException(422, "合同金额不能为空");
            }
            if (newAmount.signum() <= 0) {
                throw new BizException(422, "合同金额必须大于 0");
            }
        }

        boolean changed = !Objects.equals(newStart, c.startDate)
                || !Objects.equals(newEnd, c.endDate)
                || !sameAmount(c.amount, newAmount);
        if (expired && changed) {
            throw new BizException(422, "合同已到期，请使用续签");
        }
        boolean planReset = false;
        if (changed) {
            List<ContractBillingPlan> plans = plansOfContract(id);
            if (netApplied(plans).signum() != 0) {
                throw new BizException(422, "已有收款核销，金额与期限不可修改，请终止后重新签约");
            }
            if (reminderCount(id) > 0) {
                throw new BizException(422, "已产生催缴记录，不能重置收费计划");
            }
            if (planMapper != null && !plans.isEmpty()) {
                planMapper.delete(new LambdaQueryWrapper<ContractBillingPlan>()
                        .eq(ContractBillingPlan::getContractId, id));
                planReset = true;
            }
        }

        if (b.get("elevatorIds") != null) {
            BizProject project = projectMapper == null || c.projectId == null
                    ? null : projectMapper.selectById(c.projectId);
            if (project == null) {
                throw new BizException(422, "项目信息不可用");
            }
            List<String> ids = strList(b, "elevatorIds");
            List<String> normalized = ids == null ? List.of() : ids;
            requireProjectElevators(normalized, project);
            contractElevatorMapper.delete(new LambdaQueryWrapper<ContractElevator>()
                    .eq(ContractElevator::getContractId, id));
            for (String elevatorId : normalized) {
                ContractElevator link = new ContractElevator();
                link.id = Ids.next("ce");
                link.contractId = id;
                link.elevatorId = elevatorId;
                contractElevatorMapper.insert(link);
            }
        }

        c.startDate = newStart;
        c.endDate = newEnd;
        c.amount = newAmount;
        if (b.get("remark") != null) {
            String remark = String.valueOf(b.get("remark")).trim();
            if (remark.length() > 255) {
                throw new BizException(422, "合同备注不能超过 255 字");
            }
            c.remark = remark.isEmpty() ? null : remark;
        }
        c.updatedAt = TimeUtil.now();
        contractMapper.updateById(c);
        // updateById 默认跳过 null 字段；备注清空需显式 set null
        contractMapper.update(null,
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MaintenanceContract>()
                        .eq(MaintenanceContract::getId, id)
                        .set(MaintenanceContract::getRemark, c.remark));
        audit(operatorId, "CONTRACT_UPDATE", id, "SUCCESS",
                "contractNo:" + oldNo
                        + ", start:" + oldStart + "->" + newStart
                        + ", end:" + oldEnd + "->" + newEnd
                        + ", amount:" + oldAmount + "->" + newAmount
                        + ", remark:" + oldRemark + "->" + c.remark
                        + ", planReset:" + planReset);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contract", c);
        out.put("planReset", planReset);
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public MaintenanceContract terminate(String id, Map<String, Object> body, String operatorId) {
        MaintenanceContract c = get(id);
        if ("TERMINATED".equals(c.status)) {
            throw new BizException(422, "合同已终止");
        }
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        LocalDate date = body == null || body.get("terminateDate") == null
                ? today : date(body, "terminateDate", "终止日期格式应为 yyyy-MM-dd");
        String reason = body == null || body.get("reason") == null
                ? "" : String.valueOf(body.get("reason")).trim();
        if (reason.isEmpty()) {
            throw new BizException(422, "终止原因不能为空");
        }
        if (reason.length() > 255) {
            throw new BizException(422, "终止原因不能超过 255 字");
        }
        if (c.startDate != null && date.isBefore(c.startDate)) {
            throw new BizException(422, "终止日期不能早于合同起始日");
        }
        if (c.endDate != null && date.isAfter(c.endDate)) {
            throw new BizException(422, "终止日期不能晚于合同终止日");
        }
        if (date.isAfter(today)) {
            throw new BizException(422, "终止日期不能晚于今天");
        }
        c.status = "TERMINATED";
        c.terminateDate = date;
        c.terminateReason = reason;
        c.terminatedBy = operatorId;
        c.terminatedAt = TimeUtil.now();
        c.updatedAt = TimeUtil.now();
        contractMapper.updateById(c);
        if (projectMapper != null && c.projectId != null) {
            BizProject project = projectMapper.selectById(c.projectId);
            if (project != null && id.equals(project.contractId)) {
                project.contractEndDate = date.toString();
                projectMapper.updateById(project);
            }
        }
        audit(operatorId, "CONTRACT_TERMINATE", id, "SUCCESS",
                "terminateDate:" + date + ", reason:" + reason);
        return c;
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public MaintenanceContract renew(String id, Map<String, Object> body, String operatorId) {
        MaintenanceContract old = get(id);
        if ("TERMINATED".equals(old.status)) {
            throw new BizException(422, "合同已终止，不能续签");
        }
        if (old.projectId == null || old.projectId.isBlank()) {
            throw new BizException(422, "旧合同未挂项目，无法续签");
        }
        if (projectMapper == null) {
            throw new BizException(422, "项目信息不可用");
        }
        BizProject project = projectMapper.selectById(old.projectId);
        if (project == null) {
            throw new BizException(422, "项目不存在");
        }
        BizProject locked = lockProject(project.id);
        if (locked != null) {
            project = locked;
        }
        if (project.contractId != null && !project.contractId.isBlank() && !id.equals(project.contractId)) {
            throw new BizException(422, "请先处理项目当前合同");
        }
        LocalDate todayForActive = LocalDate.now(TimeUtil.ZONE);
        Long otherActive = contractMapper.selectCount(new LambdaQueryWrapper<MaintenanceContract>()
                .eq(MaintenanceContract::getProjectId, old.projectId)
                .eq(MaintenanceContract::getStatus, "ACTIVE")
                .ge(MaintenanceContract::getEndDate, todayForActive)
                .ne(MaintenanceContract::getId, id)
                .last("FOR UPDATE"));
        if (otherActive != null && otherActive > 0) {
            throw new BizException(422, "项目已有其他生效合同");
        }
        Map<String, Object> b = body == null ? new HashMap<>() : body;
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        LocalDate minStart = old.endDate == null ? today : old.endDate.plusDays(1);
        if (minStart.isBefore(today)) {
            minStart = today;
        }
        LocalDate start = b.get("startDate") == null ? minStart
                : date(b, "startDate", "续签起始日不能为空");
        if (start.isBefore(minStart)) {
            throw new BizException(422, "续签起始日不能早于旧合同到期日次日");
        }
        LocalDate end = date(b, "endDate", "续签终止日不能为空");
        if (end.isBefore(start)) {
            throw new BizException(422, "合同终止日不能早于起始日");
        }
        BigDecimal amount = decimalOrNull(b.get("amount"));
        if (amount == null) {
            throw new BizException(422, "合同金额不能为空");
        }
        if (amount.signum() <= 0) {
            throw new BizException(422, "合同金额必须大于 0");
        }

        MaintenanceContract created = new MaintenanceContract();
        created.id = Ids.next("ct");
        created.projectId = old.projectId;
        created.useUnitId = old.useUnitId;
        created.startDate = start;
        created.endDate = end;
        created.status = "ACTIVE";
        created.amount = amount;
        insertWithGeneratedContractNo(created);
        List<ContractElevator> links = contractElevatorMapper.selectList(
                new LambdaQueryWrapper<ContractElevator>().eq(ContractElevator::getContractId, id));
        if (links != null) {
            for (ContractElevator oldLink : links) {
                ContractElevator link = new ContractElevator();
                link.id = Ids.next("ce");
                link.contractId = created.id;
                link.elevatorId = oldLink.elevatorId;
                contractElevatorMapper.insert(link);
            }
        }
        project.contractId = created.id;
        project.contractEndDate = end.toString();
        projectMapper.updateById(project);
        audit(operatorId, "CONTRACT_RENEW", created.id, "SUCCESS", "oldContractId:" + id);
        return created;
    }

    /** 锁项目行：并发建档/续签按项目串行化；单测无 DB 时返回 null，调用方回退已读实体。 */
    private BizProject lockProject(String projectId) {
        if (projectMapper == null || projectId == null || projectId.isBlank()) {
            return null;
        }
        return projectMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<BizProject>()
                .eq("id", projectId).last("FOR UPDATE"));
    }

    /** 合同号：WB-{yyyyMM}-{三位顺序号}；唯一键冲突时重新取号重试。 */
    private void insertWithGeneratedContractNo(MaintenanceContract contract) {
        String prefix = "WB-" + LocalDate.now(TimeUtil.ZONE)
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM")) + "-";
        for (int attempt = 1; attempt <= 5; attempt++) {
            contract.contractNo = prefix + String.format("%03d", nextContractSeq(prefix));
            try {
                contractMapper.insert(contract);
                return;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                if (attempt == 5) {
                    throw e;
                }
            }
        }
    }

    private int nextContractSeq(String prefix) {
        List<MaintenanceContract> list = contractMapper.selectList(
                new LambdaQueryWrapper<MaintenanceContract>()
                        .likeRight(MaintenanceContract::getContractNo, prefix));
        int max = 0;
        if (list != null) {
            for (MaintenanceContract c : list) {
                if (c.contractNo == null || c.contractNo.length() <= prefix.length()) {
                    continue;
                }
                try {
                    max = Math.max(max, Integer.parseInt(c.contractNo.substring(prefix.length())));
                } catch (NumberFormatException ignored) {
                    // 历史号格式不符时跳过，按其余最大号继续
                }
            }
        }
        return max + 1;
    }

    private List<ContractBillingPlan> plansOfContract(String contractId) {
        if (planMapper == null) {
            return List.of();
        }
        List<ContractBillingPlan> plans = planMapper.selectList(
                new LambdaQueryWrapper<ContractBillingPlan>()
                        .eq(ContractBillingPlan::getContractId, contractId));
        return plans == null ? List.of() : plans;
    }

    private BigDecimal netApplied(List<ContractBillingPlan> plans) {
        if (applyMapper == null || plans.isEmpty()) {
            return BigDecimal.ZERO;
        }
        List<String> planIds = plans.stream().map(p -> p.id).filter(Objects::nonNull).toList();
        if (planIds.isEmpty()) {
            return BigDecimal.ZERO;
        }
        List<ContractReceiptApply> applies = applyMapper.selectList(
                new LambdaQueryWrapper<ContractReceiptApply>()
                        .in(ContractReceiptApply::getPlanId, planIds));
        BigDecimal net = BigDecimal.ZERO;
        if (applies != null) {
            for (ContractReceiptApply apply : applies) {
                if (apply.amount != null) {
                    net = net.add(apply.amount);
                }
            }
        }
        return net;
    }

    private long reminderCount(String contractId) {
        if (reminderMapper == null) {
            return 0L;
        }
        Long count = reminderMapper.selectCount(
                new LambdaQueryWrapper<com.cqwlw.maintenance.entity.ContractBillingReminder>()
                        .eq(com.cqwlw.maintenance.entity.ContractBillingReminder::getContractId, contractId));
        return count == null ? 0L : count;
    }

    public static String derivedStatus(String status, LocalDate endDate, LocalDate today) {
        if ("TERMINATED".equals(status)) {
            return "TERMINATED";
        }
        if (endDate != null && endDate.isBefore(today)) {
            return "EXPIRED";
        }
        return "ACTIVE";
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.compareTo(b) == 0;
    }

    private void audit(String operatorId, String action, String target, String result, String reason) {
        if (auditLogService == null) {
            return;
        }
        try {
            SysAuditLog entry = new SysAuditLog();
            entry.actorId = operatorId;
            entry.action = action;
            entry.target = target;
            entry.result = result;
            entry.reason = reason;
            auditLogService.append(entry);
        } catch (RuntimeException ignored) {
            // 审计失败不影响主流程
        }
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
