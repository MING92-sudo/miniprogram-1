package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.Drill;
import com.cqwlw.maintenance.entity.Company;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.Elevator;
import com.cqwlw.maintenance.entity.Fault;
import com.cqwlw.maintenance.entity.WorkOrder;
import com.cqwlw.maintenance.entity.InspectRecord;
import com.cqwlw.maintenance.entity.Knowledge;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.entity.Rescue;
import com.cqwlw.maintenance.entity.UseUnit;
import com.cqwlw.maintenance.mapper.DrillMapper;
import com.cqwlw.maintenance.mapper.CompanyMapper;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.ElevatorMapper;
import com.cqwlw.maintenance.mapper.FaultMapper;
import com.cqwlw.maintenance.mapper.InspectRecordMapper;
import com.cqwlw.maintenance.mapper.KnowledgeMapper;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.mapper.RescueMapper;
import com.cqwlw.maintenance.mapper.WorkOrderMapper;
import com.cqwlw.maintenance.mapper.UseUnitMapper;
import com.cqwlw.maintenance.util.JsonUtil;
import com.cqwlw.maintenance.util.TimeUtil;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.cqwlw.maintenance.util.JsonUtil.map;

@Service
public class DirectoryService {

    private final RescueMapper rescueMapper;
    private final FaultMapper faultMapper;
    private final DrillMapper drillMapper;
    private final InspectRecordMapper inspectMapper;
    private final MessageMapper messageMapper;
    private final KnowledgeMapper knowledgeMapper;
    private final ElevatorMapper elevatorMapper;
    private final ChecklistService checklistService;
    private final WorkOrderService workOrderService;
    private final EmployeeScopeService scopeService;
    private final EmployeeMapper employeeMapper;
    private final UseUnitMapper useUnitMapper;
    private final WorkOrderMapper workOrderMapper;
    private final CompanyMapper companyMapper;
    private final FileStorageService fileStorageService;
    private final TenantSnapshotService tenantSnapshotService;
    /** setter 注入，保持既有构造器签名；单测未注入时使用默认 SLA。 */
    private com.cqwlw.maintenance.config.AppProperties props;
    /** 读取 fault_sla_enforce_from，避免回填历史单后一次性告警洪峰。 */
    private com.cqwlw.maintenance.mapper.SysConfigMapper configMapper;
    /** 员工消息逐人收件/已读；未注入时回退旧全局消息口径。 */
    private com.cqwlw.maintenance.mapper.MessageRecipientMapper messageRecipientMapper;
    /** SLA 升级消息按人投递（可选，单测未注入则只置 escalatedAt）。 */
    private MessageDeliveryService messageDelivery;
    private EmployeeRegionService employeeRegionService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMessageDelivery(MessageDeliveryService messageDelivery) {
        this.messageDelivery = messageDelivery;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEmployeeRegionService(EmployeeRegionService employeeRegionService) {
        this.employeeRegionService = employeeRegionService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMessageRecipientMapper(
            com.cqwlw.maintenance.mapper.MessageRecipientMapper messageRecipientMapper) {
        this.messageRecipientMapper = messageRecipientMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAppProperties(com.cqwlw.maintenance.config.AppProperties props) {
        this.props = props;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setConfigMapper(com.cqwlw.maintenance.mapper.SysConfigMapper configMapper) {
        this.configMapper = configMapper;
    }

    public DirectoryService(RescueMapper rescueMapper, FaultMapper faultMapper,
                            DrillMapper drillMapper, InspectRecordMapper inspectMapper,
                            MessageMapper messageMapper, KnowledgeMapper knowledgeMapper,
                            ElevatorMapper elevatorMapper, ChecklistService checklistService,
                            WorkOrderService workOrderService, EmployeeScopeService scopeService,
                            EmployeeMapper employeeMapper, UseUnitMapper useUnitMapper,
                            WorkOrderMapper workOrderMapper, CompanyMapper companyMapper,
                            FileStorageService fileStorageService,
                            TenantSnapshotService tenantSnapshotService) {
        this.rescueMapper = rescueMapper;
        this.faultMapper = faultMapper;
        this.drillMapper = drillMapper;
        this.inspectMapper = inspectMapper;
        this.messageMapper = messageMapper;
        this.knowledgeMapper = knowledgeMapper;
        this.elevatorMapper = elevatorMapper;
        this.checklistService = checklistService;
        this.workOrderService = workOrderService;
        this.scopeService = scopeService;
        this.employeeMapper = employeeMapper;
        this.useUnitMapper = useUnitMapper;
        this.workOrderMapper = workOrderMapper;
        this.companyMapper = companyMapper;
        this.fileStorageService = fileStorageService;
        this.tenantSnapshotService = tenantSnapshotService;
    }

    // ── 救援 ──
    public Map<String, Object> createRescue(Map<String, Object> body) {
        String alarmAt = str(body.get("alarmAt"));
        String arriveAt = str(body.get("arriveAt"));
        if (WorkOrderService.isBlank(strOrEmpty(body.get("elevatorCode")))) {
            throw new BizException(422, "请选择电梯");
        }
        if (WorkOrderService.isBlank(alarmAt)) {
            throw new BizException(422, "请填写接警时间");
        }
        if (WorkOrderService.isBlank(arriveAt)) {
            throw new BizException(422, "请填写抵达时间（30 分钟法定红线需据此计算）");
        }
        String rescuedAt = str(body.get("rescuedAt"));
        Integer arriveMin = alarmAt != null && !alarmAt.isEmpty() && arriveAt != null && !arriveAt.isEmpty()
                ? (int) TimeUtil.minutesBetween(alarmAt, arriveAt) : null;
        Integer rescuedMin = alarmAt != null && !alarmAt.isEmpty() && rescuedAt != null && !rescuedAt.isEmpty()
                ? (int) TimeUtil.minutesBetween(alarmAt, rescuedAt) : null;
        boolean overtime = arriveMin != null && arriveMin > 30; // 直辖市法定时限 30 分钟
        Rescue r = new Rescue();
        r.id = Ids.next("rs");
        r.elevatorCode = strOrEmpty(body.get("elevatorCode"));
        r.trappedCount = body.get("trappedCount") == null ? 0 : ((Number) body.get("trappedCount")).intValue();
        r.descr = strOrEmpty(body.get("desc"));
        r.alarmAt = TimeUtil.parse(alarmAt);
        r.departAt = TimeUtil.parse(str(body.get("departAt")));
        r.arriveAt = TimeUtil.parse(arriveAt);
        r.rescuedAt = TimeUtil.parse(rescuedAt);
        r.arriveMinutes = arriveMin;
        r.rescuedMinutes = rescuedMin;
        r.overtime = overtime;
        r.reason = strOrEmpty(body.get("reason"));
        r.action = strOrEmpty(body.get("action"));
        r.status = rescuedAt != null && !rescuedAt.isEmpty() ? "已解除" : "处理中";
        r.createdAt = TimeUtil.now();
        rescueMapper.insert(r);
 return rescueView(r);
    }

    public Map<String, Object> rescueView(Rescue r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id);
        m.put("elevatorCode", r.elevatorCode);
        m.put("trappedCount", r.trappedCount);
        m.put("desc", r.descr);
        m.put("alarmAt", TimeUtil.format(r.alarmAt));
        m.put("departAt", TimeUtil.format(r.departAt));
        m.put("arriveAt", TimeUtil.format(r.arriveAt));
        m.put("rescuedAt", TimeUtil.format(r.rescuedAt));
        m.put("arriveMinutes", r.arriveMinutes);
        m.put("rescuedMinutes", r.rescuedMinutes);
        m.put("overtime", r.overtime);
        m.put("reason", r.reason);
        m.put("action", r.action);
        m.put("status", r.status);
        m.put("createdAt", TimeUtil.format(r.createdAt));
        return m;
    }

    public List<Map<String, Object>> listRescues() {
        return rescueMapper.selectList(new LambdaQueryWrapper<Rescue>().orderByDesc(Rescue::getCreatedAt))
                .stream().map(this::rescueView).toList();
    }

    public Map<String, Object> getRescue(String id) {
        Rescue r = rescueMapper.selectById(id);
        if (r == null) {
            throw new BizException(1404, "救援记录不存在");
        }
        return rescueView(r);
    }

    // ── 故障 ──
    public Map<String, Object> createFault(Map<String, Object> body, String empId) {
        if (WorkOrderService.isBlank(strOrEmpty(body.get("elevatorCode")))) {
            throw new BizException(422, "请选择电梯");
        }
        if (WorkOrderService.isBlank(strOrEmpty(body.get("desc")))) {
            throw new BizException(422, "请填写故障描述");
        }
        Fault f = new Fault();
        f.id = Ids.next("ft");
        f.createdBy = empId;
        f.reporterName = strOrEmpty(body.get("reporter"));
        f.reporterPhone = strOrEmpty(body.get("reporterPhone"));
        if (f.reporterName.isEmpty() || f.reporterPhone.isEmpty()) {
            Employee reporter = employeeMapper.selectById(empId);
            if (reporter != null) {
                if (f.reporterName.isEmpty()) {
                    f.reporterName = reporter.name == null ? "" : reporter.name;
                }
                if (f.reporterPhone.isEmpty()) {
                    f.reporterPhone = reporter.phone == null ? "" : reporter.phone;
                }
            }
        }
        f.elevatorCode = strOrEmpty(body.get("elevatorCode"));
        f.faultType = strOrEmpty(body.get("faultType")).isEmpty() ? "一般故障" : strOrEmpty(body.get("faultType"));
        // 困人人数：仅困人类型保留，必须为整数 1-99；非困人恒 0，禁止类型与 KPI 相互矛盾。
        boolean trappedFault = f.faultType.contains("困人");
        f.trappedCount = parseTrappedCount(body.get("trappedCount"), trappedFault);
        f.descr = strOrEmpty(body.get("desc"));
        f.siteDesc = strOrEmpty(body.get("siteDesc"));
        f.floor = strOrEmpty(body.get("floor"));
        f.photos = JsonUtil.write(body.get("photos") == null ? List.of() : body.get("photos"));
        f.status = "OPEN";
        f.handleDesc = "";
        f.createdAt = TimeUtil.now();
        int slaMinutes = trappedFault
                ? (props == null ? 30 : props.getTrappedSlaMinutes())
                : (props == null ? 240 : props.getFaultSlaMinutes());
        f.slaMinutes = slaMinutes;
        f.deadline = f.createdAt.plusMinutes(slaMinutes);
        // 到场时间只由 arriveFault 写入；建单时不得预填（否则响应时长恒 0 或负数）
        f.arrivedAt = null;
        Elevator el = elevatorMapper.selectOne(new LambdaQueryWrapper<Elevator>()
                .eq(Elevator::getElevatorCode, f.elevatorCode).last("LIMIT 1"));
        if (el == null) {
            throw new BizException(422, "电梯档案不存在，无法报修");
        }
        tenantSnapshotService.applyFault(f, el);
        insertFaultWithUniqueNo(f);
        return faultView(f);
    }

    /** 单号唯一索引兜底：同分钟并发冲突时重算当日计数再试，不得用重试次数当偏移。 */
    private void insertFaultWithUniqueNo(Fault f) {
        for (int attempt = 1; attempt <= 5; attempt++) {
            f.faultNo = nextFaultNo();
            try {
                faultMapper.insert(f);
                return;
            } catch (org.springframework.dao.DuplicateKeyException e) {
                if (attempt == 5) {
                    throw e;
                }
            }
        }
    }

    private int parseTrappedCount(Object raw, boolean trappedFault) {
        int value;
        try {
            if (raw instanceof Number number) {
                double d = number.doubleValue();
                if (!Double.isFinite(d) || d != Math.rint(d) || d < 0 || d > 99) {
                    throw new BizException(422, "困人人数必须为 0-99 的整数");
                }
                value = number.intValue();
            } else {
                value = raw == null ? 0 : Integer.parseInt(String.valueOf(raw).trim());
            }
        } catch (NumberFormatException e) {
            throw new BizException(422, "困人人数必须为整数");
        }
        if (value < 0 || value > 99 || (trappedFault && value < 1)) {
            throw new BizException(422, trappedFault ? "困人急修人数须在 1-99 之间" : "困人人数须在 0-99 之间");
        }
        return trappedFault ? value : 0;
    }

    public Map<String, Object> dispatchFault(String id, String workerId) {
        Fault f = faultMapper.selectById(id);
        if (f == null) {
            throw new BizException(1404, "急修单不存在");
        }
        if (!"OPEN".equals(f.status)) {
            throw new BizException(422, "仅待接单的急修单可派单");
        }
        Employee worker = employeeMapper.selectById(workerId);
        if (worker == null) {
            throw new BizException(1404, "维保人员不存在");
        }
        // 条件认领：与抢单同一原子谓词，避免派单把并发抢单/到场的状态覆盖回 ASSIGNED
        if (faultMapper.claimOpen(id, workerId, TimeUtil.now()) != 1) {
            throw new BizException(422, "仅待接单的急修单可派单");
        }
        f.dispatchWorkerId = workerId;
        f.dispatchedAt = TimeUtil.now();
        f.status = "ASSIGNED";
        Map<String, Object> view = faultView(f);
        enrichFaultViews(List.of(view));
        return view;
    }

    public Map<String, Object> grabFault(String id, String empId) {
        Fault f = faultOr404(id);
        if (!"OPEN".equals(f.status)) {
            throw new BizException(422, "仅待接单的急修单可抢单");
        }
        Employee me = employeeMapper.selectById(empId);
        if (me == null) {
            throw new BizException(401, "登录已过期，请重新登录");
        }
        Elevator el = elevatorMapper.selectOne(new LambdaQueryWrapper<Elevator>()
                .eq(Elevator::getElevatorCode, f.elevatorCode).last("LIMIT 1"));
        if (employeeRegionService != null) {
            employeeRegionService.hydrate(me);
        }
        List<String> mine = EmployeeRegions.of(me);
        if (!mine.isEmpty() && el != null && el.regionId != null && !mine.contains(el.regionId)) {
            throw new BizException(1403, "超出本区域范围，请联系主管派单");
        }
        if (faultMapper.claimOpen(id, empId, TimeUtil.now()) != 1) {
            throw new BizException(422, "该急修单已被其他人员认领，请刷新后查看");
        }
        f.dispatchWorkerId = empId;
        f.dispatchedAt = TimeUtil.now();
        f.status = "ASSIGNED";
        return faultView(f);
    }

    public Map<String, Object> arriveFault(String id, String empId, Double lat, Double lng) {
        Fault f = faultOr404(id);
        if (!"ASSIGNED".equals(f.status)) {
            throw new BizException(422, "仅已接单的急修单可到场打卡");
        }
        if (!empId.equals(f.dispatchWorkerId)) {
            throw new BizException(1403, "仅被指派维保人员可打卡");
        }
        if (lat == null || lng == null) {
            throw new BizException(422, "定位坐标必填");
        }
        LocalDateTime arrivedAt = TimeUtil.now();
        int updated = faultMapper.update(null, new LambdaUpdateWrapper<Fault>()
                .eq(Fault::getId, id)
                .eq(Fault::getStatus, "ASSIGNED")
                .eq(Fault::getDispatchWorkerId, empId)
                .set(Fault::getArrivedAt, arrivedAt)
                .set(Fault::getStatus, "PROCESSING"));
        if (updated != 1) {
            throw new BizException(422, "急修单已被其他请求处理，请刷新后查看");
        }
        f.arrivedAt = arrivedAt;
        f.status = "PROCESSING";
        return faultView(f);
    }

    public Map<String, Object> submitFault(String id, String empId, Map<String, Object> body) {
        Fault f = faultOr404(id);
        if (!List.of("PROCESSING", "REFUSED").contains(f.status)) {
            throw new BizException(422, "仅处置中或已退回的急修单可提交");
        }
        String beforeStatus = f.status;
        if (!empId.equals(f.dispatchWorkerId)) {
            throw new BizException(1403, "仅被指派维保人员可提交");
        }
        String reason = trimmed(body.get("faultReason"));
        if (reason.isEmpty()) {
            reason = trimmed(body.get("siteDesc"));
        }
        String handle = trimmed(body.get("handleDesc"));
        if (reason.isEmpty() || handle.isEmpty()) {
            throw new BizException(422, "故障原因与处理措施必填");
        }
        if (body.containsKey("workerSignature") && trimmed(body.get("workerSignature")).isEmpty()) {
            throw new BizException(422, "请先由维保人员签字");
        }
        if (body.get("siteDesc") != null) {
            f.siteDesc = trimmed(body.get("siteDesc"));
        }
        if (body.get("todoDesc") != null) {
            f.todoDesc = trimmed(body.get("todoDesc"));
        }
        if (body.get("repairPhotos") != null) {
            f.repairPhotos = JsonUtil.write(systemFileUrls(body.get("repairPhotos"), "维修照片"));
        }
        if (body.get("workerSignature") != null) {
            f.workerSignature = systemFileUrl(body.get("workerSignature"), "维保人员签字");
        }
        f.faultReason = reason;
        f.handleDesc = handle;
        f.finishedAt = TimeUtil.now();
        f.status = "PENDING_CONFIRM";
        int updated = faultMapper.update(null, new LambdaUpdateWrapper<Fault>()
                .eq(Fault::getId, f.id)
                .eq(Fault::getStatus, beforeStatus)
                .eq(Fault::getDispatchWorkerId, empId)
                .set(Fault::getSiteDesc, f.siteDesc)
                .set(Fault::getTodoDesc, f.todoDesc)
                .set(Fault::getRepairPhotos, f.repairPhotos)
                .set(Fault::getWorkerSignature, f.workerSignature)
                .set(Fault::getFaultReason, f.faultReason)
                .set(Fault::getHandleDesc, f.handleDesc)
                .set(Fault::getFinishedAt, f.finishedAt)
                .set(Fault::getStatus, "PENDING_CONFIRM"));
        if (updated != 1) {
            throw new BizException(422, "急修单已被其他请求提交，请刷新后查看");
        }
        return faultView(f);
    }

    public Map<String, Object> confirmFault(String id, java.util.Set<String> roles, String unitId,
                                            boolean pass, String reason) {
        return confirmFault(id, roles, unitId, pass, reason, null);
    }

    public Map<String, Object> confirmFault(String id, java.util.Set<String> roles, String unitId,
                                            boolean pass, String reason, String signature) {
        Fault f = faultOr404(id);
        if (!"PENDING_CONFIRM".equals(f.status)) {
            throw new BizException(422, "仅待使用单位确认的急修单可确认");
        }
        if (!roles.contains("CLIENT_SIGNER")) {
            throw new BizException(1403, "需使用单位签字人角色");
        }
        checkUnit(f, unitId);
        if (pass) {
            String sig = systemFileUrl(signature, "签名");
            int updated = sig.isEmpty()
                    ? faultMapper.closePending(id)
                    : faultMapper.closePendingWithSignature(id, sig);
            if (updated != 1) {
                throw new BizException(422, "急修单已被其他请求确认，请刷新后查看");
            }
            f.status = "CLOSED";
            f.confirmedAt = TimeUtil.now();
            if (!sig.isEmpty()) {
                f.signature = sig;
            }
        } else {
            if (reason.trim().isEmpty()) {
                throw new BizException(422, "拒绝原因必填");
            }
            if (faultMapper.refusePending(id, reason) != 1) {
                throw new BizException(422, "急修单已被其他请求处理，请刷新后查看");
            }
            f.status = "REFUSED";
            f.refuseReason = reason;
        }
        return faultView(f);
    }

    public Map<String, Object> cancelFault(String id, java.util.Set<String> roles, String reason,
                                           String empId, String unitId) {
        Fault f = faultOr404(id);
        if (reason.trim().isEmpty()) {
            throw new BizException(422, "取消原因必填");
        }
        if ("CLOSED".equals(f.status) || "CANCELLED".equals(f.status)) {
            throw new BizException(422, "已闭环/已取消的急修单不可取消");
        }
        boolean beforeAccept = "OPEN".equals(f.status);
        if (beforeAccept) {
            if (!roles.contains("CLIENT_ADMIN")) {
                throw new BizException(1403, "接单前仅使用单位管理员可取消");
            }
            checkUnit(f, unitId);
        } else {
            if (!roles.contains("MAINT_SUP")) {
                throw new BizException(1403, "接单后仅维保主管可取消");
            }
            requireFaultReadAccess(f, empId);
        }
        String beforeStatus = f.status;
        f.status = "CANCELLED";
        f.cancelReason = reason;
        int updated = faultMapper.update(null, new LambdaUpdateWrapper<Fault>()
                .eq(Fault::getId, f.id)
                .eq(Fault::getStatus, beforeStatus)
                .set(Fault::getStatus, "CANCELLED")
                .set(Fault::getCancelReason, reason));
        if (updated != 1) {
            throw new BizException(422, "急修单状态已变更，请刷新后重试");
        }
        return faultView(f);
    }

    /** 服务评价（仅已闭环、1-5 星、一次性） */
    public Map<String, Object> evaluate(String id, java.util.Set<String> roles, String unitId,
                                        Map<String, Object> body) {
        Fault f = faultOr404(id);
        if (!"CLOSED".equals(f.status)) {
            throw new BizException(422, "仅已闭环的急修单可评价");
        }
        if (roles.stream().noneMatch(r -> r.startsWith("CLIENT"))) {
            throw new BizException(1403, "仅使用单位可评价");
        }
        checkUnit(f, unitId);
        if (f.evaluatedAt != null) {
            throw new BizException(422, "该急修单已评价");
        }
        int score = body.get("score") instanceof Number n ? n.intValue() : 0;
        if (score < 1 || score > 5) {
            throw new BizException(422, "评分须为 1-5 星");
        }
        String text = trimmed(body.get("text"));
        LocalDateTime evaluatedAt = TimeUtil.now();
        int updated = faultMapper.update(null, new LambdaUpdateWrapper<Fault>()
                .eq(Fault::getId, f.id)
                .eq(Fault::getStatus, "CLOSED")
                .isNull(Fault::getEvaluatedAt)
                .set(Fault::getEvaluateScore, score)
                .set(Fault::getEvaluateText, text)
                .set(Fault::getEvaluatedAt, evaluatedAt));
        if (updated != 1) {
            throw new BizException(422, "该急修单已评价或状态已变更");
        }
        f.evaluateScore = score;
        f.evaluateText = text;
        f.evaluatedAt = evaluatedAt;
        return faultView(f);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelay = 780000)
    public void scanEscalation() {
        LocalDateTime enforceFrom = faultSlaEnforceFrom();
        LambdaQueryWrapper<Fault> query = new LambdaQueryWrapper<Fault>()
                .isNotNull(Fault::getDeadline).isNull(Fault::getEscalatedAt)
                .notIn(Fault::getStatus, List.of("CLOSED", "CANCELLED"));
        if (enforceFrom != null) {
            query.ge(Fault::getCreatedAt, enforceFrom);
        }
        for (Fault f : faultMapper.selectList(query)) {
            if (!f.deadline.isBefore(TimeUtil.now())) {
                continue;
            }
            // 条件更新抢占，多实例/多轮扫描只升级一次
            LambdaUpdateWrapper<Fault> update = new LambdaUpdateWrapper<>();
            update.eq(Fault::getId, f.id)
                    .isNull(Fault::getEscalatedAt)
                    .set(Fault::getEscalatedAt, TimeUtil.now());
            if (faultMapper.update(null, update) == 1) {
                org.slf4j.LoggerFactory.getLogger(DirectoryService.class)
                        .warn("急修单 SLA 超时升级: id={}", f.id);
                if (messageDelivery != null) {
                    Message msg = new Message();
                    msg.id = Ids.next("msg");
                    msg.title = "急修 SLA 超时";
                    msg.content = "急修单 " + (f.faultNo == null ? f.id : f.faultNo)
                            + " 已于 " + TimeUtil.format(f.deadline) + " 超过 SLA，请尽快处理。";
                    msg.createdAt = TimeUtil.now();
                    msg.readFlag = false;
                    messageDelivery.sendToEmployees(msg, escalationTargets(f));
                }
            }
        }
    }

    /** 优先通知派工对象；无派工时通知维保主管/班组长/经理。 */
    private List<String> escalationTargets(Fault f) {
        if (f.dispatchWorkerId != null && !f.dispatchWorkerId.isBlank()) {
            return List.of(f.dispatchWorkerId);
        }
        Set<String> roles = Set.of("MAINT_SUP", "LEADER", "MAINT_MGR");
        return employeeMapper.selectList(null).stream()
                .filter(e -> !Boolean.FALSE.equals(e.enabled))
                .filter(e -> roles.contains(com.cqwlw.maintenance.auth.RoleCatalog.canonical(e.role)))
                .map(e -> e.id).toList();
    }

    /** 迁移前创建的历史单只回填期限、不触发升级；配置缺失/格式非法时不得触发历史单告警洪峰。 */
    private LocalDateTime faultSlaEnforceFrom() {
        if (configMapper == null) {
            return null;
        }
        var config = configMapper.selectOne(new LambdaQueryWrapper<com.cqwlw.maintenance.entity.SysConfig>()
                .eq(com.cqwlw.maintenance.entity.SysConfig::getCfgKey, "fault_sla_enforce_from")
                .last("LIMIT 1"));
        if (config == null) {
            return null;
        }
        LocalDateTime parsed = TimeUtil.parse(config.cfgValue);
        if (parsed == null && config.cfgValue != null && !config.cfgValue.isBlank()) {
            // 格式非法时按“仅升级新单”处理，避免历史过期单一次性升级/告警
            org.slf4j.LoggerFactory.getLogger(DirectoryService.class)
                    .warn("fault_sla_enforce_from 配置格式非法，仅升级新单: {}", config.cfgValue);
            return TimeUtil.now();
        }
        return parsed;
    }

    private void checkUnit(Fault f, String unitId) {
        if (unitId == null || unitId.isBlank() || f.useUnitId == null || !unitId.equals(f.useUnitId)) {
            throw new BizException(1403, "仅本单位急修单可操作");
        }
    }

    private Fault faultOr404(String id) {
        Fault f = faultMapper.selectById(id);
        if (f == null) {
            throw new BizException(1404, "急修单不存在");
        }
        return f;
    }

    private static int positiveInt(String raw, int fallback) {
        try {
            return raw == null || raw.isBlank() ? fallback : Math.max(1, Integer.parseInt(raw));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String trimmed(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    /** 签字/照片只允许落本系统已存在 /files/ 文件；归一化为本地路径，外部域名不得进入监管/PDF 链路。 */
    private String systemFileUrl(Object raw, String label) {
        String url = trimmed(raw);
        if (url.isEmpty()) {
            return "";
        }
        String fileId = FileStorageService.fileIdFromUrl(url);
        if (fileId == null || fileStorageService.urlOf(fileId).isEmpty()) {
            throw new BizException(422, label + "必须来自本系统文件");
        }
        return "/files/" + fileId;
    }

    private List<String> systemFileUrls(Object raw, String label) {
        if (!(raw instanceof List<?> list)) {
            throw new BizException(422, label + "格式不正确");
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            String url = trimmed(item);
            if (url.isEmpty()) {
                continue;
            }
            String fileId = FileStorageService.fileIdFromUrl(url);
            if (fileId == null || fileStorageService.urlOf(fileId).isEmpty()) {
                throw new BizException(422, label + "必须来自本系统文件");
            }
            out.add("/files/" + fileId);
        }
        return out;
    }

    /** 急修单编号：BWJX + yyyyMMddHHmm + 当日 3 位顺序 = 19 位 */
    private String nextFaultNo() {
        String prefix = "BWJX" + TimeUtil.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"));
        long count = faultMapper.selectCount(new LambdaQueryWrapper<Fault>()
                .likeRight(Fault::getFaultNo, prefix));
        return prefix + String.format("%03d", count + 1);
    }

    public Map<String, Object> faultView(Fault f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.id);
        m.put("faultNo", f.faultNo == null || f.faultNo.isBlank() ? f.id : f.faultNo);
        m.put("createdBy", f.createdBy == null ? "" : f.createdBy);
        m.put("reporterName", f.reporterName == null ? "" : f.reporterName);
        m.put("reporterPhone", f.reporterPhone == null ? "" : f.reporterPhone);
        m.put("elevatorCode", f.elevatorCode);
        m.put("faultType", f.faultType);
        m.put("trappedCount", f.trappedCount == null ? 0 : f.trappedCount);
        m.put("floor", f.floor == null ? "" : f.floor);
        m.put("desc", f.descr);
        m.put("siteDesc", f.siteDesc == null ? "" : f.siteDesc);
        m.put("arrivedAt", TimeUtil.format(f.arrivedAt));
        m.put("dispatchedAt", TimeUtil.format(f.dispatchedAt));
        m.put("finishedAt", TimeUtil.format(f.finishedAt));
        m.put("rescuedAt", TimeUtil.format(f.rescuedAt));
        m.put("todoDesc", f.todoDesc == null ? "" : f.todoDesc);
        m.put("photos", JsonUtil.readStringList(f.photos).stream()
                .map(fileStorageService::resolveStoredUrl).collect(Collectors.toList()));
        m.put("repairPhotos", JsonUtil.readStringList(f.repairPhotos).stream()
                .map(fileStorageService::resolveStoredUrl).collect(Collectors.toList()));
        m.put("status", f.status);
        m.put("result", f.handleDesc);
        m.put("faultReason", f.faultReason == null ? "" : f.faultReason);
        m.put("workerSignature", fileStorageService.resolveStoredUrl(f.workerSignature));
        m.put("signature", fileStorageService.resolveStoredUrl(f.signature));
        m.put("confirmedAt", f.confirmedAt == null ? "" : TimeUtil.format(f.confirmedAt));
        m.put("evaluateScore", f.evaluateScore == null ? 0 : f.evaluateScore);
        m.put("evaluateText", f.evaluateText == null ? "" : f.evaluateText);
        m.put("evaluatedAt", f.evaluatedAt == null ? "" : TimeUtil.format(f.evaluatedAt));
        m.put("createdAt", TimeUtil.format(f.createdAt));
        // 管理端派单/详情展示：SLA、代报修来源、取消/拒签原因、升级标记
        m.put("dispatchWorkerId", f.dispatchWorkerId == null ? "" : f.dispatchWorkerId);
        m.put("slaMinutes", f.slaMinutes == null ? "" : f.slaMinutes);
        m.put("deadline", TimeUtil.format(f.deadline));
        m.put("proxySource", f.proxySource == null ? "" : f.proxySource);
        m.put("recordingNo", f.recordingNo == null ? "" : f.recordingNo);
        m.put("escalatedAt", TimeUtil.format(f.escalatedAt));
        m.put("cancelReason", f.cancelReason == null ? "" : f.cancelReason);
        m.put("refuseReason", f.refuseReason == null ? "" : f.refuseReason);
        // 困人救援判定与响应时长（报修→到场分钟数）为派生字段，员工/客户/管理端共用同一口径
        m.put("rescue", (f.trappedCount != null && f.trappedCount > 0)
                || (f.faultType != null && f.faultType.contains("困人")));
        m.put("responseMinutes", f.arrivedAt != null && f.createdAt != null
                ? java.time.Duration.between(f.createdAt, f.arrivedAt).toMinutes() : null);
        return m;
    }

    /** 急修数据范围谓词：故障列表与统计报表共用，避免两套口径。 */
    public LambdaQueryWrapper<Fault> scopedFaultQuery(Employee me) {
        return scopedFaultQuery(me, me == null ? null : me.id);
    }

    public LambdaQueryWrapper<Fault> scopedFaultQuery(Employee me, String empId) {
        Set<String> creatorIds = scopeService.visibleCreatorIds(me);
        LambdaQueryWrapper<Fault> w = new LambdaQueryWrapper<>();
        if (creatorIds != null) {
            w.and(root -> {
                if (!creatorIds.isEmpty()) {
                    root.in(Fault::getCreatedBy, creatorIds).or().eq(Fault::getDispatchWorkerId, empId)
                            .or().in(Fault::getDispatchWorkerId, creatorIds);
                } else {
                    root.eq(Fault::getDispatchWorkerId, empId);
                }
                root.or(open -> {
                    open.eq(Fault::getStatus, "OPEN");
                    List<String> mine = me == null ? List.of() : EmployeeRegions.of(me);
                    if (!mine.isEmpty()) {
                        StringBuilder placeholders = new StringBuilder();
                        for (int i = 0; i < mine.size(); i++) {
                            if (i > 0) {
                                placeholders.append(',');
                            }
                            placeholders.append('{').append(i).append('}');
                        }
                        open.apply("NOT EXISTS (SELECT 1 FROM elevator pool_el "
                                + "WHERE pool_el.elevator_code = fault.elevator_code "
                                + "AND pool_el.region_id IS NOT NULL "
                                + "AND pool_el.region_id NOT IN (" + placeholders + "))",
                                mine.toArray());
                    }
                });
            });
        }
        return w;
    }

    public Map<String, Object> listFaults(Map<String, String> query, String empId) {
        Employee me = scopeService.require(empId);
        LambdaQueryWrapper<Fault> w = scopedFaultQuery(me, empId);
        String status = query.get("status");
        if (status != null && !status.isEmpty()) {
            w.eq(Fault::getStatus, status);
        }
        if ("1".equals(query.get("trapped"))) {
            w.and(x -> x.gt(Fault::getTrappedCount, 0).or().like(Fault::getFaultType, "困人"));
        } else if ("0".equals(query.get("trapped"))) {
            w.and(x -> x.and(y -> y.isNull(Fault::getTrappedCount).or().le(Fault::getTrappedCount, 0))
                    .and(y -> y.isNull(Fault::getFaultType).or().notLike(Fault::getFaultType, "困人")));
        }
        // 急修优先：困人单跨页排前，再按报修时间倒序（与 C-21/详情 rescue 口径一致）
        w.orderByDesc(Fault::getTrappedCount).orderByDesc(Fault::getCreatedAt);
        Page<Fault> result = faultMapper.selectPage(new Page<>(positiveInt(query.get("page"), 1),
                positiveInt(query.get("size"), 20)), w);
        List<Fault> current = result.getRecords() == null ? List.of() : result.getRecords();
        List<Map<String, Object>> views = current.stream().map(this::faultView).toList();
        if (!views.isEmpty()) {
            enrichFaultViews(views);
        }
        return Map.of("list", views, "total", (int) result.getTotal());
    }

    /** 急修单视图增强：登记人姓名 + 电梯名称 + 使用单位名（一梯一档预览/PDF 用） */
    private void enrichFaultViews(List<Map<String, Object>> views) {
        if (views == null || views.isEmpty()) {
            return;
        }
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, String> phones = new LinkedHashMap<>();
        List<Employee> employeeRows = employeeMapper.selectList(null);
        for (Employee e : employeeRows == null ? List.<Employee>of() : employeeRows) {
            names.put(e.id, e.name);
            phones.put(e.id, e.phone == null ? "" : e.phone);
        }
        Map<String, Elevator> elevators = new LinkedHashMap<>();
        List<Elevator> elevatorRows = elevatorMapper.selectList(null);
        for (Elevator el : elevatorRows == null ? List.<Elevator>of() : elevatorRows) {
            elevators.put(el.elevatorCode, el);
        }
        Set<String> unitIds = new java.util.LinkedHashSet<>();
        for (Map<String, Object> v : views) {
            String by = String.valueOf(v.get("createdBy"));
            if (by.startsWith(UnitPortalService.REPORTER_PREFIX)) {
                unitIds.add(by.substring(UnitPortalService.REPORTER_PREFIX.length()));
            }
            Elevator el = elevators.get(String.valueOf(v.get("elevatorCode")));
            if (el != null && el.useUnitId != null && !el.useUnitId.isBlank()) {
                unitIds.add(el.useUnitId);
            }
        }
        Map<String, String> unitNames = new java.util.HashMap<>();
        if (!unitIds.isEmpty()) {
            List<UseUnit> unitRows = useUnitMapper.selectList(new LambdaQueryWrapper<UseUnit>()
                    .in(UseUnit::getId, unitIds));
            for (UseUnit unit : unitRows == null ? List.<UseUnit>of() : unitRows) {
                unitNames.put(unit.id, unit.unitName == null ? "" : unit.unitName);
            }
        }
        List<Company> companyRows = companyMapper.selectList(null);
        Company comp = companyRows == null ? null : companyRows.stream().findFirst().orElse(null);
        for (Map<String, Object> v : views) {
            String by = String.valueOf(v.get("createdBy"));
            String storedName = v.get("reporterName") == null ? "" : String.valueOf(v.get("reporterName")).trim();
            String storedPhone = v.get("reporterPhone") == null ? "" : String.valueOf(v.get("reporterPhone")).trim();
            if (by.startsWith(UnitPortalService.REPORTER_PREFIX)) {
                String unitId = by.substring(UnitPortalService.REPORTER_PREFIX.length());
                v.put("createdByName", storedName.isEmpty()
                        ? "使用单位报修（" + unitNames.getOrDefault(unitId, "") + "）" : storedName);
                v.put("reporterPhone", storedPhone);
            } else {
                v.put("createdByName", storedName.isEmpty()
                        ? (by.isEmpty() ? "" : names.getOrDefault(by, by)) : storedName);
                v.put("reporterPhone", storedPhone.isEmpty()
                        ? (by.isEmpty() ? "" : phones.getOrDefault(by, "")) : storedPhone);
            }
            String dispatchId = String.valueOf(v.get("dispatchWorkerId"));
            v.put("dispatchedWorkerName", "null".equals(dispatchId) || dispatchId.isEmpty()
                    ? "" : names.getOrDefault(dispatchId, dispatchId));
            v.put("companyName", comp == null || comp.name == null ? "" : comp.name);
            Elevator el = elevators.get(String.valueOf(v.get("elevatorCode")));
            v.put("elevatorName", el == null || el.displayName() == null ? "" : el.displayName());
            v.put("useUnitName", el == null || el.useUnitId == null ? "" : unitNames.getOrDefault(el.useUnitId, ""));
            v.put("regCode", el == null || el.regCode == null ? "" : el.regCode);
            v.put("model", el == null || el.model == null ? "" : el.model);
            v.put("location", el == null || el.location == null ? "" : el.location);
            v.put("stationsDoors", el == null || el.stationsDoors == null ? "" : el.stationsDoors);
            v.put("ratedSpec", el == null ? "" : ratedSpec(el));
            v.put("insideNumber", el == null || el.insideNumber == null ? "" : el.insideNumber);
            v.put("projectId", el == null || el.projectId == null ? "" : el.projectId);
            v.put("projectName", el == null || el.projectName == null ? "" : el.projectName);
            v.put("category", el == null || el.category == null ? "" : el.category);
            v.put("specialType", el == null || el.specialType == null ? "" : el.specialType);
            v.put("factoryNumber", el == null || el.factoryNumber == null ? "" : el.factoryNumber);
            v.put("deviceCode", el == null || el.deviceCode == null ? "" : el.deviceCode);
            v.put("manufacturer", el == null || el.manufacturer == null ? "" : el.manufacturer);
            v.put("driveMode", el == null || el.driveMode == null ? "" : el.driveMode);
            v.put("ratedLoadSpec", el == null || el.ratedLoad == null ? ""
                    : el.ratedLoad + " " + (el.ratedLoadUnit == null ? "kg" : el.ratedLoadUnit));
            v.put("ratedSpeedSpec", el == null || el.ratedSpeed == null ? ""
                    : el.ratedSpeed.stripTrailingZeros().toPlainString() + " "
                    + (el.ratedSpeedUnit == null ? "m/s" : el.ratedSpeedUnit));
        }
    }

    /** 额定载重/速度组合文案（急修单 PDF 用） */
    private String ratedSpec(Elevator el) {
        StringBuilder sb = new StringBuilder();
        if (el.ratedLoad != null) {
            sb.append(el.ratedLoad).append(el.ratedLoadUnit == null ? "kg" : el.ratedLoadUnit);
        }
        if (el.ratedSpeed != null) {
            if (sb.length() > 0) {
                sb.append(" / ");
            }
            sb.append(el.ratedSpeed).append(el.ratedSpeedUnit == null ? "m/s" : el.ratedSpeedUnit);
        }
        return sb.toString();
    }

    private String useUnitName(String useUnitId) {
        var uu = useUnitMapper.selectById(useUnitId);
        return uu == null || uu.unitName == null ? "" : uu.unitName;
    }

    private Set<String> requireFaultReadAccess(Fault f, String empId) {
        Employee me = scopeService.require(empId);
        Set<String> creatorIds = scopeService.visibleCreatorIds(me);
        boolean visible = creatorIds == null || (f.createdBy != null && creatorIds.contains(f.createdBy))
                || ("OPEN".equals(f.status) && poolVisible(f, me))
                || java.util.Objects.equals(empId, f.dispatchWorkerId)
                || (f.dispatchWorkerId != null && creatorIds.contains(f.dispatchWorkerId));
        if (!visible) {
            throw new BizException(1403, "仅可查看本人、本班组或本区域待认领的急修单");
        }
        return creatorIds;
    }

    private boolean poolVisible(Fault f, Employee me) {
        Elevator el = elevatorMapper.selectOne(new LambdaQueryWrapper<Elevator>()
                .eq(Elevator::getElevatorCode, f.elevatorCode).last("LIMIT 1"));
        // 与 grabFault 的区域口径一致：任一侧未分区不拦截，集合内无交集则拒绝。
        List<String> mine = me == null ? List.of() : EmployeeRegions.of(me);
        return me == null || mine.isEmpty() || el == null || el.regionId == null || mine.contains(el.regionId);
    }

    private void requireFaultOperator(Fault f, String empId) {
        Set<String> creatorIds = requireFaultReadAccess(f, empId);
        // creatorIds=null 与列表一致，表示管理角色不限数据域；普通作业人员只能操作派给本人的单。
        if (creatorIds != null && !java.util.Objects.equals(empId, f.dispatchWorkerId)) {
            throw new BizException(1403, "仅被派单作业人员或管理角色可操作急修单");
        }
    }

    public Map<String, Object> getClientFault(String id, String unitId) {
        Fault f = faultOr404(id);
        checkUnit(f, unitId);
        Map<String, Object> view = faultView(f);
        enrichFaultViews(List.of(view));
        return view;
    }

    public Map<String, Object> getFault(String id, String empId) {
        Fault f = faultOr404(id);
        requireFaultReadAccess(f, empId);
        Map<String, Object> view = faultView(f);
        enrichFaultViews(List.of(view));
        return view;
    }

    /** 维修过程字段（小程序急修单详情页）：现场情况/待办事项/处理结果/维修结束时间/安全解救时刻 */
    public Map<String, Object> updateFault(String id, Map<String, Object> body, String empId) {
        Fault f = faultOr404(id);
        requireFaultOperator(f, empId);
        if (!List.of("OPEN", "ASSIGNED", "PROCESSING", "REFUSED").contains(f.status)) {
            throw new BizException(1003, "当前状态不允许修改维修过程或处理结果");
        }
        String beforeStatus = f.status;
        if (body.get("siteDesc") != null) {
            f.siteDesc = strOrEmpty(body.get("siteDesc"));
        }
        if (body.get("todoDesc") != null) {
            f.todoDesc = strOrEmpty(body.get("todoDesc"));
        }
        if (body.get("handleDesc") != null) {
            f.handleDesc = strOrEmpty(body.get("handleDesc"));
        }
        if (body.get("repairPhotos") != null) {
            f.repairPhotos = JsonUtil.write(systemFileUrls(body.get("repairPhotos"), "维修照片"));
        }
        if (body.get("workerSignature") != null) {
            f.workerSignature = systemFileUrl(body.get("workerSignature"), "维保人员签字");
        }
        if (body.get("finishedAt") != null) {
            f.finishedAt = TimeUtil.parse(strOrEmpty(body.get("finishedAt")));
        }
        if (body.get("rescuedAt") != null) {
            f.rescuedAt = TimeUtil.parse(strOrEmpty(body.get("rescuedAt")));
        }
        int updated = faultMapper.update(null, new LambdaUpdateWrapper<Fault>()
                .eq(Fault::getId, f.id)
                .eq(Fault::getStatus, beforeStatus)
                .set(Fault::getSiteDesc, f.siteDesc)
                .set(Fault::getTodoDesc, f.todoDesc)
                .set(Fault::getHandleDesc, f.handleDesc)
                .set(Fault::getRepairPhotos, f.repairPhotos)
                .set(Fault::getWorkerSignature, f.workerSignature)
                .set(Fault::getFinishedAt, f.finishedAt)
                .set(Fault::getRescuedAt, f.rescuedAt));
        if (updated != 1) {
            throw new BizException(422, "急修单状态已变更，请刷新后重试");
        }
        Map<String, Object> view = faultView(f);
        enrichFaultViews(List.of(view));
        return view;
    }

    public Map<String, Object> closeFault(String id, Map<String, Object> body, String empId) {
        Fault f = faultOr404(id);
        requireFaultOperator(f, empId);
        if ("CLOSED".equals(f.status)) {
            return faultView(f);
        }
        // 七态急修闭环只能由使用单位通过 /unit/faults/{id}/confirm 确认，员工不得代确认。
        throw new BizException(1403, "急修闭环须由使用单位确认，员工不可代签关闭");
    }

    // ── 应急演练 ──
    public Map<String, Object> listDrills() {
        List<Drill> drills = drillMapper.selectList(new LambdaQueryWrapper<Drill>()
                .orderByDesc(Drill::getDrillDate));
        long halfYearAgo = System.currentTimeMillis() - 182L * 86400000;
        List<String> covered = new ArrayList<>();
        for (Drill d : drills) {
            if (d.drillDate != null && TimeUtil.toMillis(d.drillDate.atStartOfDay()) >= halfYearAgo
                    && !covered.contains(d.category)) {
                covered.add(d.category);
            }
        }
        List<String> all = elevatorMapper.selectList(null).stream()
                .map(e -> e.category).filter(c -> c != null && !c.isEmpty())
                .distinct().toList();
        List<String> missing = all.stream().filter(c -> !covered.contains(c)).toList();
        List<Map<String, Object>> views = drills.stream().map(this::drillView).toList();
        return map("list", views, "coverage", map("covered", covered, "missing", missing));
    }

    private Map<String, Object> drillView(Drill d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.id);
        m.put("drillDate", TimeUtil.formatDate(d.drillDate));
        m.put("category", d.category);
        m.put("scene", d.scene);
        m.put("participants", d.participants);
        m.put("process", d.process);
        m.put("problems", d.problems);
        m.put("actions", d.actions);
        m.put("createdAt", TimeUtil.format(d.createdAt));
        return m;
    }

    public Map<String, Object> createDrill(Map<String, Object> body) {
        String drillDate = str(body.get("drillDate"));
        if (drillDate == null || drillDate.isEmpty()) {
            throw new BizException(422, "请填写演练日期");
        }
        String category = str(body.get("category"));
        if (category == null || category.isEmpty()) {
            throw new BizException(422, "请选择电梯品种");
        }
        Drill d = new Drill();
        d.id = Ids.next("dr");
        d.drillDate = TimeUtil.parseDate(drillDate);
        d.category = category;
        d.scene = strOrEmpty(body.get("scene"));
        d.participants = strOrEmpty(body.get("participants"));
        d.process = strOrEmpty(body.get("process"));
        d.problems = strOrEmpty(body.get("problems"));
        d.actions = strOrEmpty(body.get("actions"));
        d.createdAt = TimeUtil.now();
        drillMapper.insert(d);
        return drillView(d);
    }

    // ── 自行检查 ──
    public List<Map<String, Object>> listInspects() {
        LocalDate now = LocalDate.now(TimeUtil.ZONE);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Elevator el : elevatorMapper.selectList(new LambdaQueryWrapper<Elevator>()
                .orderByAsc(Elevator::getId))) {
            InspectRecord rec = inspectMapper.selectOne(new LambdaQueryWrapper<InspectRecord>()
                    .eq(InspectRecord::getElevatorId, el.id)
                    .orderByDesc(InspectRecord::getInspectDate).last("LIMIT 1"));
            String status = "未检";
            if (rec != null) {
                status = "已完成";
            } else if (el.nextCheckDate != null && el.nextCheckDate.minusDays(30).isBefore(now)) {
                status = "逾期未检";
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("elevatorId", el.id);
            m.put("elevatorName", el.displayName());
            m.put("elevatorCode", el.elevatorCode);
            m.put("category", el.category == null ? "" : el.category);
            m.put("nextCheckDate", TimeUtil.formatDate(el.nextCheckDate));
            m.put("lastInspectDate", rec == null ? "" : TimeUtil.formatDate(rec.inspectDate));
            m.put("status", status);
            out.add(m);
        }
        return out;
    }

    public Map<String, Object> inspectTemplate(String elevatorId) {
        Elevator el = elevatorId == null || elevatorId.isEmpty() ? null : elevatorMapper.selectById(elevatorId);
        String appendix = checklistService.appendix(el == null ? "" : el.category);
        return map("appendix", appendix, "items", checklistService.templateItems(appendix));
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> createInspect(Map<String, Object> body) {
        List<Map<String, Object>> items = body.get("items") == null
                ? List.of() : (List<Map<String, Object>>) body.get("items");
        if (items.isEmpty()) {
            throw new BizException(422, "请至少填写 1 项检查结果");
        }
        long unmarked = items.stream().filter(i -> WorkOrderService.isBlank(str(i.get("result")))).count();
        if (unmarked > 0) {
            throw new BizException(422, "尚有 " + unmarked + " 项未填写检查结果");
        }
        List<Map<String, Object>> abnormal = items.stream()
                .filter(i -> "ABNORMAL".equals(str(i.get("result")))).toList();
        long noDesc = abnormal.stream().filter(i -> WorkOrderService.isBlank(str(i.get("abnormalDesc")))).count();
        if (noDesc > 0) {
            throw new BizException(422, "不合格项请填写问题描述");
        }
        String inspectorSign = str(body.get("inspectorSign"));
        String reviewerSign = str(body.get("reviewerSign"));
        if (WorkOrderService.isBlank(inspectorSign)) {
            throw new BizException(422, "请完成检查人员签字");
        }
        if (WorkOrderService.isBlank(reviewerSign)) {
            throw new BizException(422, "请完成审核人员签字");
        }
        InspectRecord r = new InspectRecord();
        r.id = Ids.next("in");
        r.elevatorId = strOrEmpty(body.get("elevatorId"));
        r.inspectDate = LocalDate.now(TimeUtil.ZONE);
        r.itemTotal = items.size();
        r.abnormalCount = abnormal.size();
        r.problems = abnormal.stream()
                .map(i -> str(i.get("name")) + "：" + str(i.get("abnormalDesc")))
                .reduce((a, b) -> a + "；" + b).orElse("");
        r.inspectorSign = inspectorSign;
        r.reviewerSign = reviewerSign;
        inspectMapper.insert(r);
        return JsonUtil.map(
                "id", r.id,
                "elevatorId", r.elevatorId,
                "inspectDate", TimeUtil.formatDate(r.inspectDate),
                "itemTotal", r.itemTotal,
                "abnormalCount", r.abnormalCount,
                "problems", r.problems,
                "inspectorSign", r.inspectorSign,
                "reviewerSign", r.reviewerSign);
    }

    public Map<String, Object> listMessages(Map<String, String> query) {
        List<Map<String, Object>> views = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                        .isNull(Message::getUseUnitId)
                        .orderByDesc(Message::getCreatedAt)).stream()
                .map(this::messageView).toList();
        return workOrderService.paginate(views, query);
    }

    /** 员工消息按收件人过滤；只返回当前账号可见的消息，已读状态按人计算。 */
    public Map<String, Object> listMessages(Map<String, String> query, String employeeId) {
        if (messageRecipientMapper == null || employeeId == null || employeeId.isBlank()) {
            return listMessages(query);
        }
        List<String> ids = messageRecipientMapper.messageIdsForEmployee(employeeId);
        if (ids.isEmpty()) {
            return JsonUtil.map("list", List.of(), "total", 0);
        }
        java.util.Set<String> read = new java.util.HashSet<>(
                messageRecipientMapper.readMessageIdsForEmployee(employeeId));
        List<Map<String, Object>> views = messageMapper.selectList(new LambdaQueryWrapper<Message>()
                        .in(Message::getId, ids)
                        .isNull(Message::getUseUnitId)
                        .orderByDesc(Message::getCreatedAt)).stream()
                .map(m -> messageView(m, read.contains(m.id))).toList();
        return workOrderService.paginate(views, query);
    }

    private Map<String, Object> messageView(Message msg) {
        return messageView(msg, Boolean.TRUE.equals(msg.readFlag));
    }

    private Map<String, Object> messageView(Message msg, boolean read) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", msg.id);
        m.put("title", msg.title);
        m.put("content", msg.content);
        m.put("createdAt", TimeUtil.format(msg.createdAt));
        m.put("read", read);
        return m;
    }

    public Map<String, Object> unreadCount() {
        Long c = messageMapper.selectCount(new LambdaQueryWrapper<Message>()
                .isNull(Message::getUseUnitId)
                .eq(Message::getReadFlag, false));
        return map("count", c == null ? 0 : c);
    }

    public Map<String, Object> unreadCount(String employeeId) {
        if (messageRecipientMapper == null || employeeId == null || employeeId.isBlank()) {
            return unreadCount();
        }
        return map("count", (long) messageRecipientMapper.unreadCount(employeeId));
    }

    public Map<String, Object> readMessage(String id) {
        Message msg = messageMapper.selectById(id);
        // 员工中心只可读员工消息：客户消息（use_unit_id 非空）与不存在同 1404（无存在性 oracle）
        if (msg == null || msg.useUnitId != null) {
            throw new BizException(1404, "消息不存在");
        }
        msg.readFlag = true;
        messageMapper.updateById(msg);
        return map("ok", true);
    }

    public Map<String, Object> readMessage(String id, String employeeId) {
        if (messageRecipientMapper == null || employeeId == null || employeeId.isBlank()) {
            return readMessage(id);
        }
        if (messageRecipientMapper.existsForEmployee(id, employeeId) == 0) {
            throw new BizException(1404, "消息不存在");
        }
        messageRecipientMapper.markRead(id, employeeId, TimeUtil.now());
        return map("ok", true);
    }

    public Map<String, Object> readAll() {
        for (Message msg : messageMapper.selectList(new LambdaQueryWrapper<Message>()
                .isNull(Message::getUseUnitId)
                .eq(Message::getReadFlag, false))) {
            msg.readFlag = true;
            messageMapper.updateById(msg);
        }
        return map("ok", true);
    }

    public Map<String, Object> readAll(String employeeId) {
        if (messageRecipientMapper == null || employeeId == null || employeeId.isBlank()) {
            return readAll();
        }
        messageRecipientMapper.markAllRead(employeeId, TimeUtil.now());
        return map("ok", true);
    }

    // ── 知识库 ──
    public Map<String, Object> listKnowledge(Map<String, String> query) {
        List<Knowledge> list = knowledgeMapper.selectList(null);
        String keyword = query.get("keyword");
        if (keyword != null && !keyword.isEmpty()) {
            String k = keyword.toLowerCase();
            list = list.stream().filter(x -> x.title != null && x.title.toLowerCase().contains(k)).toList();
        }
        List<Map<String, Object>> views = list.stream().map(x ->
                JsonUtil.map("id", x.id, "title", x.title, "tag", x.tag, "content", x.content)).toList();
        return map("list", views, "total", views.size());
    }

    static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    static String strOrEmpty(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
