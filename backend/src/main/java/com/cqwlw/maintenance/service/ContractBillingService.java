package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.BizException;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractBillingPlan;
import com.cqwlw.maintenance.entity.ContractBillingReminder;
import com.cqwlw.maintenance.entity.ContractReceipt;
import com.cqwlw.maintenance.entity.ContractReceiptApply;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.entity.SysAuditLog;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractBillingPlanMapper;
import com.cqwlw.maintenance.mapper.ContractBillingReminderMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptApplyMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ContractBillingService {

    private static final Logger log = LoggerFactory.getLogger(ContractBillingService.class);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final MaintenanceContractMapper contractMapper;
    private final ContractBillingPlanMapper planMapper;
    private final ContractReceiptMapper receiptMapper;
    private final ContractReceiptApplyMapper applyMapper;
    private final BizProjectMapper projectMapper;
    private final AuditLogService auditLogService;
    /** 催缴依赖沿用 setter 注入，保持既有 6 参构造器不变。 */
    private ContractBillingReminderMapper reminderMapper;
    private MessageMapper messageMapper;
    private BillingSubscribePushService subscribePushService;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSubscribePushService(BillingSubscribePushService subscribePushService) {
        this.subscribePushService = subscribePushService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setReminderMapper(ContractBillingReminderMapper reminderMapper) {
        this.reminderMapper = reminderMapper;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMessageMapper(MessageMapper messageMapper) {
        this.messageMapper = messageMapper;
    }

    public ContractBillingService(MaintenanceContractMapper contractMapper,
                                  ContractBillingPlanMapper planMapper,
                                  ContractReceiptMapper receiptMapper,
                                  ContractReceiptApplyMapper applyMapper,
                                  BizProjectMapper projectMapper,
                                  AuditLogService auditLogService) {
        this.contractMapper = contractMapper;
        this.planMapper = planMapper;
        this.receiptMapper = receiptMapper;
        this.applyMapper = applyMapper;
        this.projectMapper = projectMapper;
        this.auditLogService = auditLogService;
    }

    public Map<String, Object> listPlan(String contractId) {
        requireContract(contractId);
        return planView(contractId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> generatePlan(String contractId, Map<String, Object> body, String operatorId) {
        MaintenanceContract contract = requireContract(contractId);
        if ("TERMINATED".equals(contract.status)) {
            throw new BizException(422, "合同已终止，不能生成收费计划");
        }
        if (contract.amount == null) {
            throw new BizException(422, "合同金额为空，无法生成收费计划");
        }
        if (contract.startDate == null || contract.endDate == null || contract.endDate.isBefore(contract.startDate)) {
            throw new BizException(422, "合同起止日期无效，无法生成收费计划");
        }
        int months = periodMonths(body);
        String dueDateAnchor = dueDateAnchor(body);
        List<ContractBillingPlan> existing = plansOf(contractId);
        if (!existing.isEmpty() && hasApplies(existing)) {
            throw new BizException(422, "已有核销记录，不能调整收费计划");
        }
        if (!existing.isEmpty()) {
            planMapper.delete(new LambdaQueryWrapper<ContractBillingPlan>()
                    .eq(ContractBillingPlan::getContractId, contractId));
        }

        List<Period> periods = splitPeriods(contract.startDate, contract.endDate, months);
        BigDecimal total = contract.amount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal per = total.divide(BigDecimal.valueOf(periods.size()), 2, RoundingMode.HALF_UP);
        BigDecimal used = ZERO;
        for (int i = 0; i < periods.size(); i++) {
            Period period = periods.get(i);
            BigDecimal amount = i == periods.size() - 1 ? total.subtract(used) : per;
            used = used.add(amount);
            ContractBillingPlan p = new ContractBillingPlan();
            p.id = Ids.next("bp");
            p.contractId = contractId;
            p.periodNo = period.no();
            p.periodStart = period.start();
            p.periodEnd = period.end();
            p.dueDate = "PERIOD_START".equals(dueDateAnchor) ? period.start() : period.end();
            p.amount = amount;
            p.status = "ACTIVE";
            planMapper.insert(p);
        }
        applyUnappliedReceipts(contractId);
        audit(operatorId, "CONTRACT_BILLING_PLAN_GENERATE", contractId, "SUCCESS",
                "periodMonths=" + months + ",dueDateAnchor=" + dueDateAnchor);
        return planView(contractId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> addReceipt(String contractId, Map<String, Object> body, String operatorId) {
        requireContract(contractId);
        // 同一合同的收款串行化，避免两笔并发各自按同一快照把同一期次全额冲抵
        lockContract(contractId);
        BigDecimal amount = money(str(body, "amount"), "收款金额");
        if (amount.compareTo(ZERO) <= 0) {
            throw new BizException(422, "收款金额必须大于 0");
        }
        LocalDate payDate = parseDate(body.get("payDate"), "收款日期不能为空");
        ContractReceipt r = new ContractReceipt();
        r.id = Ids.next("rcpt");
        r.contractId = contractId;
        r.amount = amount;
        r.payDate = payDate;
        r.payer = trimToNull(str(body, "payer"));
        r.payMethod = trimToNull(str(body, "payMethod"));
        r.voucherFileId = trimToNull(str(body, "voucherFileId"));
        r.operatorId = operatorId;
        r.remark = trimToNull(str(body, "remark"));
        r.createdAt = TimeUtil.now();
        receiptMapper.insert(r);
        allocateReceipt(r);
        audit(operatorId, "CONTRACT_RECEIPT_CREATE", r.id, "SUCCESS", "contractId=" + contractId);
        return receiptView(r);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> voidReceipt(String receiptId, String operatorId) {
        ContractReceipt original = receiptMapper.selectById(receiptId);
        if (original == null) {
            throw new BizException(1404, "收款流水不存在");
        }
        if (original.amount == null || original.amount.compareTo(ZERO) <= 0) {
            throw new BizException(422, "红字流水不可再次冲销");
        }
        lockContract(original.contractId);
        Long voided = receiptMapper.selectCount(new LambdaQueryWrapper<ContractReceipt>()
                .eq(ContractReceipt::getVoidOfReceiptId, receiptId));
        if (voided != null && voided > 0) {
            throw new BizException(422, "该流水已冲销");
        }

        ContractReceipt negative = new ContractReceipt();
        negative.id = Ids.next("rcpt");
        negative.contractId = original.contractId;
        negative.amount = original.amount.negate();
        negative.payDate = LocalDate.now(TimeUtil.ZONE);
        negative.payer = original.payer;
        negative.payMethod = original.payMethod;
        negative.voucherFileId = original.voucherFileId;
        negative.operatorId = operatorId;
        negative.remark = "红字冲销：" + (original.remark == null ? original.id : original.remark);
        negative.voidOfReceiptId = original.id;
        negative.createdAt = TimeUtil.now();
        try {
            receiptMapper.insert(negative);
        } catch (DuplicateKeyException e) {
            throw new BizException(422, "该流水已冲销");
        }
        for (ContractReceiptApply a : appliesOf(receiptId)) {
            ContractReceiptApply n = new ContractReceiptApply();
            n.id = Ids.next("bra");
            n.receiptId = negative.id;
            n.planId = a.planId;
            n.amount = a.amount.negate();
            applyMapper.insert(n);
        }
        audit(operatorId, "CONTRACT_RECEIPT_VOID", negative.id, "SUCCESS", "originalId=" + receiptId);
        return receiptView(negative);
    }

    public Map<String, Object> ledger(String contractId) {
        MaintenanceContract contract = requireContract(contractId);
        List<ContractBillingPlan> plans = plansOf(contractId);
        Map<String, BigDecimal> appliedByPlan = appliedByPlan(plans);
        List<ContractReceipt> receipts = receiptsOf(contractId);
        List<Map<String, Object>> planRows = new ArrayList<>();
        BigDecimal receivable = ZERO;
        BigDecimal received = ZERO;
        BigDecimal unapplied = ZERO;
        for (ContractBillingPlan p : plans) {
            BigDecimal applied = appliedByPlan.getOrDefault(p.id, ZERO);
            planRows.add(planRow(p, applied));
            receivable = receivable.add(p.amount);
        }
        List<Map<String, Object>> receiptRows = new ArrayList<>();
        Map<String, List<ContractReceiptApply>> appliesByReceipt = appliesByReceipt(receipts);
        for (ContractReceipt r : receipts) {
            received = received.add(r.amount);
            List<ContractReceiptApply> applies = appliesByReceipt.getOrDefault(r.id, List.of());
            BigDecimal appliedToReceipt = ZERO;
            List<Map<String, Object>> applyRows = new ArrayList<>();
            for (ContractReceiptApply a : applies) {
                appliedToReceipt = appliedToReceipt.add(a.amount);
                Map<String, Object> applyRow = new LinkedHashMap<>();
                applyRow.put("id", a.id);
                applyRow.put("planId", a.planId);
                applyRow.put("amount", a.amount);
                applyRows.add(applyRow);
            }
            unapplied = unapplied.add(r.amount.subtract(appliedToReceipt));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.id);
            row.put("contractId", r.contractId);
            row.put("amount", r.amount);
            row.put("payDate", TimeUtil.formatDate(r.payDate));
            row.put("payer", r.payer);
            row.put("payMethod", r.payMethod);
            row.put("voucherFileId", r.voucherFileId);
            row.put("operatorId", r.operatorId);
            row.put("remark", r.remark);
            row.put("voidOfReceiptId", r.voidOfReceiptId);
            row.put("createdAt", TimeUtil.format(r.createdAt));
            row.put("unapplied", r.amount.subtract(appliedToReceipt));
            row.put("applies", applyRows);
            receiptRows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contractId", contract.id);
        out.put("contractNo", contract.contractNo);
        out.put("projectId", contract.projectId);
        out.put("useUnitId", contract.useUnitId);
        out.put("receivable", receivable);
        out.put("received", received);
        out.put("unapplied", unapplied);
        out.put("plans", planRows);
        out.put("receipts", receiptRows);
        return out;
    }

    public Map<String, Object> summary() {
        return summary(null);
    }

    public Map<String, Object> summary(Set<String> visibleContractIds) {
        List<MaintenanceContract> contracts = contractMapper.selectList(null);
        if (visibleContractIds != null) {
            contracts = contracts.stream().filter(c -> visibleContractIds.contains(c.id)).toList();
        }
        List<ContractBillingPlan> plans = planMapper.selectList(null);
        List<ContractReceipt> receipts = receiptMapper.selectList(null);
        Map<String, BigDecimal> appliedByPlan = appliedByPlan(plans);
        Map<String, BigDecimal> receivedByContract = new HashMap<>();
        Map<String, BigDecimal> unappliedByContract = new HashMap<>();
        Map<String, List<ContractReceiptApply>> appliesByReceipt = appliesByReceipt(receipts);
        for (ContractReceipt r : receipts) {
            receivedByContract.merge(r.contractId, r.amount, BigDecimal::add);
            BigDecimal applied = ZERO;
            for (ContractReceiptApply a : appliesByReceipt.getOrDefault(r.id, List.of())) {
                applied = applied.add(a.amount);
            }
            unappliedByContract.merge(r.contractId, r.amount.subtract(applied), BigDecimal::add);
        }
        Map<String, BizProject> projects = new HashMap<>();
        if (projectMapper != null) {
            for (BizProject p : projectMapper.selectList(null)) {
                projects.put(p.id, p);
            }
        }

        BigDecimal receivable = ZERO;
        BigDecimal received = ZERO;
        BigDecimal owed = ZERO;
        BigDecimal overdue = ZERO;
        BigDecimal due = ZERO;
        BigDecimal unapplied = ZERO;
        List<Map<String, Object>> overduePlans = new ArrayList<>();
        List<Map<String, Object>> paidPlans = new ArrayList<>();
        Map<String, Map<String, Object>> groups = new LinkedHashMap<>();
        for (MaintenanceContract c : contracts) {
            received = received.add(receivedByContract.getOrDefault(c.id, ZERO));
            unapplied = unapplied.add(unappliedByContract.getOrDefault(c.id, ZERO));
            Map<String, Object> group = groups.computeIfAbsent(c.projectId == null ? "" : c.projectId, key -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("projectId", c.projectId);
                BizProject p = projects.get(c.projectId);
                row.put("projectName", p == null || p.name == null ? "" : p.name);
                row.put("useUnitId", p == null ? "" : p.useUnitId);
                row.put("useUnitName", "");
                row.put("receivable", ZERO);
                row.put("received", ZERO);
                row.put("owed", ZERO);
                return row;
            });
            for (ContractBillingPlan p : plans) {
                if (!Objects.equals(p.contractId, c.id)) {
                    continue;
                }
                BigDecimal applied = appliedByPlan.getOrDefault(p.id, ZERO);
                BigDecimal unpaid = p.amount.subtract(applied).max(ZERO);
                String status = statusOf(p, applied);
                receivable = receivable.add(p.amount);
                group.put("receivable", ((BigDecimal) group.get("receivable")).add(p.amount));
                if ("OVERDUE".equals(status)) {
                    overdue = overdue.add(unpaid);
                    overduePlans.add(planSummaryRow(c, p, applied, unpaid));
                }
                if (p.dueDate != null && !p.dueDate.isAfter(LocalDate.now(TimeUtil.ZONE))) {
                    due = due.add(unpaid);
                }
                if ("PAID".equals(status)) {
                    paidPlans.add(planSummaryRow(c, p, applied, unpaid));
                }
                if ("OVERDUE".equals(status)) {
                    group.put("owed", ((BigDecimal) group.get("owed")).add(unpaid));
                }
            }
            group.put("received", ((BigDecimal) group.get("received"))
                    .add(receivedByContract.getOrDefault(c.id, ZERO)));
        }
        // 状态在脱敏前派生，金额掩码角色仍能看到收费状态
        for (Map<String, Object> group : groups.values()) {
            BigDecimal groupReceivable = (BigDecimal) group.get("receivable");
            BigDecimal groupReceived = (BigDecimal) group.get("received");
            BigDecimal groupOwed = (BigDecimal) group.get("owed");
            String groupStatus = groupReceivable.signum() > 0 && groupReceived.compareTo(groupReceivable) >= 0
                    ? "PAID"
                    : groupOwed.signum() > 0 ? "OVERDUE" : groupReceived.signum() > 0 ? "PARTIAL" : "UNPAID";
            group.put("status", groupStatus);
            group.put("statusText", groupStatusText(groupStatus));
        }
        owed = overdue;

        Map<String, ContractBillingReminder> lastByContract = new HashMap<>();
        if (reminderMapper != null) {
            List<ContractBillingReminder> reminders = reminderMapper.selectList(null);
            if (reminders != null) {
                for (ContractBillingReminder r : reminders) {
                    ContractBillingReminder prev = lastByContract.get(r.contractId);
                    if (prev == null || (r.createdAt != null
                            && (prev.createdAt == null || r.createdAt.isAfter(prev.createdAt)))) {
                        lastByContract.put(r.contractId, r);
                    }
                }
            }
        }
        Map<String, Object> lastReminders = new LinkedHashMap<>();
        lastByContract.forEach((contractId, r) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("contractId", contractId);
            row.put("planId", r.planId);
            row.put("channel", r.channel);
            row.put("source", r.operatorId);
            row.put("lastRemindAt", TimeUtil.format(r.createdAt));
            lastReminders.put(contractId, row);
        });

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("receivable", receivable);
        out.put("received", received);
        out.put("owed", owed);
        out.put("overdue", overdue);
        out.put("due", due);
        out.put("unapplied", unapplied);
        out.put("overduePlans", overduePlans);
        out.put("paidPlans", paidPlans);
        out.put("groups", new ArrayList<>(groups.values()));
        out.put("lastReminders", lastReminders);
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> remind(String contractId, Map<String, Object> body, String operatorId) {
        if (reminderMapper == null || messageMapper == null) {
            throw new BizException(422, "催缴服务不可用");
        }
        MaintenanceContract contract = requireContract(contractId);
        // 30 天防重是查后插：锁合同行让并发手动催缴串行化
        lockContract(contractId);
        String planId = trimToNull(str(body, "planId"));
        String channel = trimToNull(str(body, "channel"));
        if (channel == null) {
            channel = "SITE_MSG";
        }
        if (!"SITE_MSG".equals(channel) && !"SHARE".equals(channel)) {
            throw new BizException(422, "催缴渠道仅支持 SITE_MSG/SHARE");
        }

        LambdaQueryWrapper<ContractBillingReminder> recentQuery = new LambdaQueryWrapper<ContractBillingReminder>()
                .eq(ContractBillingReminder::getContractId, contractId)
                .ge(ContractBillingReminder::getCreatedAt, LocalDateTime.now(TimeUtil.ZONE).minusDays(30));
        if (planId == null) {
            recentQuery.isNull(ContractBillingReminder::getPlanId);
        } else {
            recentQuery.eq(ContractBillingReminder::getPlanId, planId);
        }
        List<ContractBillingReminder> recent = reminderMapper.selectList(
                recentQuery.orderByDesc(ContractBillingReminder::getCreatedAt).last("LIMIT 1 FOR UPDATE"));
        if (recent != null && !recent.isEmpty()) {
            throw new BizException(422,
                    "30 天内已催缴，上次提醒时间：" + TimeUtil.format(recent.get(0).createdAt));
        }

        List<ContractBillingPlan> plans = plansOf(contractId);
        Map<String, BigDecimal> appliedByPlan = appliedByPlan(plans);
        if (planId != null) {
            ContractBillingPlan target = plans.stream()
                    .filter(p -> planId.equals(p.id)).findFirst()
                    .orElseThrow(() -> new BizException(422, "期次不存在或不属于该合同"));
            if (unpaidOf(target, appliedByPlan).compareTo(ZERO) <= 0) {
                throw new BizException(422, "该期次已结清，无需催缴");
            }
        } else if (plans.stream().noneMatch(p -> unpaidOf(p, appliedByPlan).compareTo(ZERO) > 0)) {
            throw new BizException(422, "没有待催缴期次");
        }

        String useUnitId = contract.useUnitId;
        if (projectMapper != null && contract.projectId != null) {
            BizProject project = projectMapper.selectById(contract.projectId);
            if (project != null && project.useUnitId != null && !project.useUnitId.isBlank()) {
                useUnitId = project.useUnitId;
            }
        }
        if (useUnitId == null || useUnitId.isBlank()) {
            throw new BizException(422, "项目未绑定使用单位，无法催缴");
        }

        LocalDateTime now = TimeUtil.now();
        ContractBillingReminder reminder = new ContractBillingReminder();
        reminder.id = Ids.next("br");
        reminder.contractId = contractId;
        reminder.planId = planId;
        reminder.channel = channel;
        reminder.operatorId = operatorId;
        reminder.createdAt = now;
        reminderMapper.insert(reminder);

        if ("SITE_MSG".equals(channel)) {
            BigDecimal unpaidTotal = ZERO;
            for (ContractBillingPlan plan : plans) {
                if (planId == null || planId.equals(plan.id)) {
                    unpaidTotal = unpaidTotal.add(unpaidOf(plan, appliedByPlan));
                }
            }
            String amountText = unpaidTotal.setScale(2, RoundingMode.HALF_UP).toPlainString() + "元";
            String content = "合同 " + (contract.contractNo == null ? contractId : contract.contractNo)
                    + " 存在未缴费用，请及时登录使用单位门户查看并缴费。";
            Message msg = new Message();
            msg.id = Ids.next("msg");
            msg.useUnitId = useUnitId;
            msg.title = "合同缴费提醒";
            msg.content = content;
            msg.createdAt = now;
            msg.readFlag = false;
            messageMapper.insert(msg);
            pushAfterCommit(contractId, planId, useUnitId, content, amountText, now);
        }
        audit(operatorId, "CONTRACT_BILLING_REMIND", reminder.id, "SUCCESS", "contractId=" + contractId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", reminder.id);
        out.put("contractId", contractId);
        out.put("planId", planId);
        out.put("channel", channel);
        out.put("useUnitId", useUnitId);
        out.put("lastRemindAt", TimeUtil.format(now));
        return out;
    }

    /** 订阅消息在催缴事务提交后发送，失败不影响催缴结果。 */
    private void pushAfterCommit(String contractId, String planId, String useUnitId,
                                 String content, String amountText, LocalDateTime now) {
        if (subscribePushService == null) {
            return;
        }
        Runnable push = () -> {
            try {
                subscribePushService.pushForReminder(contractId, planId, useUnitId,
                        "合同缴费提醒", content, amountText, now);
            } catch (RuntimeException e) {
                // 发送失败只记录，不改变催缴结果
            }
        };
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(
                            new org.springframework.transaction.support.TransactionSynchronization() {
                                @Override
                                public void afterCommit() {
                                    push.run();
                                }
                            });
        } else {
            push.run();
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> remindText(String contractId, String planId, boolean fullAmount) {
        Map<String, Object> data = ledger(contractId);
        List<Map<String, Object>> plans = (List<Map<String, Object>>) data.get("plans");
        Map<String, Object> target = null;
        if (planId != null && !planId.isBlank()) {
            for (Map<String, Object> p : plans) {
                if (planId.equals(String.valueOf(p.get("id")))) {
                    target = p;
                    break;
                }
            }
        } else {
            for (Map<String, Object> p : plans) {
                Object unpaid = p.get("unpaid");
                if (unpaid instanceof BigDecimal b && b.compareTo(ZERO) > 0) {
                    target = p;
                    break;
                }
            }
        }
        if (target == null) {
            throw new BizException(422, "没有待催缴期次");
        }
        String amountText = fullAmount
                ? ((BigDecimal) target.get("unpaid")).setScale(2, RoundingMode.HALF_UP).toPlainString() + " 元"
                : "金额已按权限隐藏";
        String text = "【合同缴费提醒】您好，合同 " + String.valueOf(data.get("contractNo"))
                + " 第 " + String.valueOf(target.get("periodNo")) + " 期费用 " + amountText
                + "，到期日 " + String.valueOf(target.get("dueDate")) + "，当前"
                + String.valueOf(target.get("statusText")) + "，请及时登录使用单位门户查看并缴费。";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contractId", contractId);
        out.put("planId", target.get("id"));
        out.put("title", "合同缴费提醒");
        out.put("text", text);
        return out;
    }

    private Map<String, Object> planSummaryRow(MaintenanceContract c, ContractBillingPlan p,
                                               BigDecimal applied, BigDecimal unpaid) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("contractId", c.id);
        row.put("contractNo", c.contractNo);
        row.put("projectId", c.projectId);
        row.put("planId", p.id);
        row.put("periodNo", p.periodNo);
        row.put("dueDate", TimeUtil.formatDate(p.dueDate));
        row.put("amount", p.amount);
        row.put("applied", applied);
        row.put("unpaid", unpaid);
        return row;
    }

    public String contractIdOfReceipt(String receiptId) {
        ContractReceipt r = receiptMapper.selectById(receiptId);
        return r == null ? null : r.contractId;
    }

    /** 锁合同行：收款/冲销按合同串行化；单测无 DB 时返回 null，不影响后续逻辑。 */
    private void lockContract(String contractId) {
        if (contractId == null || contractId.isBlank()) {
            return;
        }
        contractMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<MaintenanceContract>()
                .eq("id", contractId).last("FOR UPDATE"));
    }

    private MaintenanceContract requireContract(String contractId) {
        MaintenanceContract c = contractMapper.selectById(contractId);
        if (c == null) {
            throw new BizException(1404, "合同不存在");
        }
        return c;
    }

    private List<ContractBillingPlan> plansOf(String contractId) {
        List<ContractBillingPlan> plans = planMapper.selectList(new LambdaQueryWrapper<ContractBillingPlan>()
                .eq(ContractBillingPlan::getContractId, contractId)
                .orderByAsc(ContractBillingPlan::getDueDate)
                .orderByAsc(ContractBillingPlan::getPeriodNo));
        return plans == null ? List.of() : plans;
    }

    private List<ContractReceipt> receiptsOf(String contractId) {
        List<ContractReceipt> receipts = receiptMapper.selectList(new LambdaQueryWrapper<ContractReceipt>()
                .eq(ContractReceipt::getContractId, contractId)
                .orderByAsc(ContractReceipt::getPayDate)
                .orderByAsc(ContractReceipt::getCreatedAt));
        return receipts == null ? List.of() : receipts;
    }

    private List<ContractReceiptApply> appliesOf(String receiptId) {
        List<ContractReceiptApply> applies = applyMapper.selectList(
                new LambdaQueryWrapper<ContractReceiptApply>().eq(ContractReceiptApply::getReceiptId, receiptId));
        return applies == null ? List.of() : applies;
    }

    private Map<String, List<ContractReceiptApply>> appliesByReceipt(List<ContractReceipt> receipts) {
        Map<String, List<ContractReceiptApply>> out = new HashMap<>();
        if (receipts == null || receipts.isEmpty()) {
            return out;
        }
        List<String> ids = receipts.stream().map(r -> r.id).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return out;
        }
        List<ContractReceiptApply> applies = applyMapper.selectList(
                new LambdaQueryWrapper<ContractReceiptApply>().in(ContractReceiptApply::getReceiptId, ids));
        if (applies != null) {
            for (ContractReceiptApply a : applies) {
                out.computeIfAbsent(a.receiptId, k -> new ArrayList<>()).add(a);
            }
        }
        return out;
    }

    private Map<String, BigDecimal> appliedByPlan(List<ContractBillingPlan> plans) {
        return appliedByPlan(plans, false);
    }

    private Map<String, BigDecimal> appliedByPlan(List<ContractBillingPlan> plans, boolean lock) {
        Map<String, BigDecimal> out = new HashMap<>();
        if (plans == null || plans.isEmpty()) {
            return out;
        }
        List<String> ids = plans.stream().map(p -> p.id).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            return out;
        }
        LambdaQueryWrapper<ContractReceiptApply> query = new LambdaQueryWrapper<ContractReceiptApply>()
                .in(ContractReceiptApply::getPlanId, ids);
        if (lock) {
            query.last("FOR UPDATE");
        }
        List<ContractReceiptApply> applies = applyMapper.selectList(query);
        if (applies != null) {
            for (ContractReceiptApply a : applies) {
                out.merge(a.planId, a.amount, BigDecimal::add);
            }
        }
        return out;
    }

    private boolean hasApplies(List<ContractBillingPlan> plans) {
        // 全额红字冲销后正负核销净额为 0，仍应允许调整计划（旧 apply 行保留作历史留痕）
        return appliedByPlan(plans).values().stream().anyMatch(v -> v != null && v.signum() != 0);
    }

    private void allocateReceipt(ContractReceipt receipt) {
        if (receipt.amount == null || receipt.amount.compareTo(ZERO) <= 0) {
            return;
        }
        List<ContractBillingPlan> plans = plansOf(receipt.contractId);
        if (plans.isEmpty()) {
            return;
        }
        // 锁定读：并发收款各自基于旧快照会把同一期次全额各冲一次
        Map<String, BigDecimal> appliedByPlan = appliedByPlan(plans, true);
        Set<String> alreadyTouched = new HashSet<>();
        for (ContractReceiptApply a : appliesOf(receipt.id)) {
            alreadyTouched.add(a.planId);
        }
        BigDecimal remaining = receipt.amount;
        for (ContractBillingPlan p : plans) {
            if (alreadyTouched.contains(p.id)) {
                continue;
            }
            BigDecimal unpaid = p.amount.subtract(appliedByPlan.getOrDefault(p.id, ZERO)).max(ZERO);
            BigDecimal use = unpaid.min(remaining);
            if (use.compareTo(ZERO) <= 0) {
                continue;
            }
            ContractReceiptApply a = new ContractReceiptApply();
            a.id = Ids.next("bra");
            a.receiptId = receipt.id;
            a.planId = p.id;
            a.amount = use;
            applyMapper.insert(a);
            appliedByPlan.merge(p.id, use, BigDecimal::add);
            remaining = remaining.subtract(use);
            if (remaining.compareTo(ZERO) <= 0) {
                break;
            }
        }
    }

    private void applyUnappliedReceipts(String contractId) {
        for (ContractReceipt r : receiptsOf(contractId)) {
            BigDecimal applied = ZERO;
            for (ContractReceiptApply a : appliesOf(r.id)) {
                applied = applied.add(a.amount);
            }
            if (r.amount.subtract(applied).compareTo(ZERO) > 0) {
                allocateReceipt(r);
            }
        }
    }

    private Map<String, Object> planView(String contractId) {
        List<ContractBillingPlan> plans = plansOf(contractId);
        Map<String, BigDecimal> appliedByPlan = appliedByPlan(plans);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ContractBillingPlan p : plans) {
            rows.add(planRow(p, appliedByPlan.getOrDefault(p.id, ZERO)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contractId", contractId);
        out.put("plans", rows);
        return out;
    }

    private Map<String, Object> planRow(ContractBillingPlan p, BigDecimal applied) {
        String status = statusOf(p, applied);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", p.id);
        row.put("contractId", p.contractId);
        row.put("periodNo", p.periodNo);
        row.put("periodStart", TimeUtil.formatDate(p.periodStart));
        row.put("periodEnd", TimeUtil.formatDate(p.periodEnd));
        row.put("dueDate", TimeUtil.formatDate(p.dueDate));
        row.put("amount", p.amount);
        row.put("applied", applied);
        row.put("unpaid", p.amount.subtract(applied).max(ZERO));
        row.put("status", status);
        row.put("statusText", statusText(status));
        return row;
    }

    private Map<String, Object> receiptView(ContractReceipt r) {
        List<Map<String, Object>> applyRows = new ArrayList<>();
        for (ContractReceiptApply a : appliesOf(r.id)) {
            Map<String, Object> applyRow = new LinkedHashMap<>();
            applyRow.put("id", a.id);
            applyRow.put("receiptId", a.receiptId);
            applyRow.put("planId", a.planId);
            applyRow.put("amount", a.amount);
            applyRows.add(applyRow);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", r.id);
        out.put("contractId", r.contractId);
        out.put("amount", r.amount);
        out.put("payDate", TimeUtil.formatDate(r.payDate));
        out.put("payer", r.payer);
        out.put("payMethod", r.payMethod);
        out.put("voucherFileId", r.voucherFileId);
        out.put("operatorId", r.operatorId);
        out.put("remark", r.remark);
        out.put("voidOfReceiptId", r.voidOfReceiptId);
        out.put("applies", applyRows);
        return out;
    }

    private String dueDateAnchor(Map<String, Object> body) {
        String raw = trimToNull(str(body, "dueDateAnchor"));
        if (raw == null || "PERIOD_END".equalsIgnoreCase(raw)) {
            return "PERIOD_END";
        }
        if ("PERIOD_START".equalsIgnoreCase(raw)) {
            return "PERIOD_START";
        }
        throw new BizException(422, "到期日锚点仅支持 PERIOD_START/PERIOD_END");
    }

    private int periodMonths(Map<String, Object> body) {
        String cycle = trimToNull(str(body, "cycle"));
        if (cycle != null) {
            return switch (cycle.toUpperCase()) {
                case "MONTH" -> 1;
                case "QUARTER" -> 3;
                case "YEAR" -> 12;
                default -> throw new BizException(422, "分期周期仅支持 MONTH/QUARTER/YEAR");
            };
        }
        String raw = str(body, "periodMonths");
        if (raw == null || raw.isBlank()) {
            throw new BizException(422, "请选择分期周期");
        }
        try {
            int months = Integer.parseInt(raw.trim());
            if (months != 1 && months != 3 && months != 12) {
                throw new BizException(422, "分期周期仅支持 1/3/12 个月");
            }
            return months;
        } catch (NumberFormatException e) {
            throw new BizException(422, "分期周期必须为数字");
        }
    }

    private List<Period> splitPeriods(LocalDate start, LocalDate end, int months) {
        List<Period> out = new ArrayList<>();
        LocalDate cursor = start;
        int no = 1;
        while (!cursor.isAfter(end)) {
            LocalDate next = YearMonth.from(cursor).plusMonths(months - 1).atEndOfMonth();
            if (next.isAfter(end)) {
                next = end;
            }
            out.add(new Period(no++, cursor, next));
            cursor = next.plusDays(1);
        }
        // 尾期不足常规期一半时并入上一期，避免几天尾期按整期金额均摊
        if (out.size() > 1) {
            Period last = out.get(out.size() - 1);
            Period prev = out.get(out.size() - 2);
            long lastDays = ChronoUnit.DAYS.between(last.start(), last.end()) + 1;
            long prevDays = ChronoUnit.DAYS.between(prev.start(), prev.end()) + 1;
            if (lastDays * 2 < prevDays) {
                out.remove(out.size() - 1);
                out.set(out.size() - 1, new Period(prev.no(), prev.start(), end));
            }
        }
        return out;
    }

    private BigDecimal unpaidOf(ContractBillingPlan p, Map<String, BigDecimal> appliedByPlan) {
        if (p.amount == null) {
            return ZERO;
        }
        return p.amount.subtract(appliedByPlan.getOrDefault(p.id, ZERO)).max(ZERO);
    }

    private String statusOf(ContractBillingPlan p, BigDecimal applied) {
        if (p.amount == null || applied.compareTo(p.amount) >= 0) {
            return "PAID";
        }
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        if (p.dueDate == null) {
            return "PENDING";
        }
        if (p.dueDate.isBefore(today)) {
            return "OVERDUE";
        }
        return p.dueDate.isEqual(today) ? "DUE" : "PENDING";
    }

    private String statusText(Object status) {
        return switch (String.valueOf(status)) {
            case "PAID" -> "已收";
            case "DUE" -> "该收";
            case "OVERDUE" -> "欠费";
            default -> "未到期";
        };
    }

    private String groupStatusText(String status) {
        return switch (status) {
            case "PAID" -> "已结清";
            case "OVERDUE" -> "逾期";
            case "PARTIAL" -> "部分";
            default -> "未收";
        };
    }

    private BigDecimal money(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(422, field + "不能为空");
        }
        try {
            return new BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            throw new BizException(422, field + "必须为数字");
        }
    }

    private LocalDate parseDate(Object value, String missingMsg) {
        if (value == null || String.valueOf(value).isBlank()) {
            throw new BizException(422, missingMsg);
        }
        try {
            return LocalDate.parse(String.valueOf(value).trim());
        } catch (DateTimeParseException e) {
            throw new BizException(422, "日期格式应为 yyyy-MM-dd");
        }
    }

    private static String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static String trimToNull(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        return s.trim();
    }

    private void audit(String actorId, String action, String target, String result, String reason) {
        try {
            SysAuditLog a = new SysAuditLog();
            a.actorId = actorId;
            a.action = action;
            a.target = target;
            a.result = result;
            a.reason = reason;
            auditLogService.append(a);
        } catch (RuntimeException ex) {
            log.warn("收费审计落库失败（不影响主流程）: {}", ex.getMessage());
        }
    }

    private record Period(int no, LocalDate start, LocalDate end) {
    }
}
