package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ContractBillingPlan;
import com.cqwlw.maintenance.entity.ContractBillingReminder;
import com.cqwlw.maintenance.entity.ContractReceiptApply;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ContractBillingPlanMapper;
import com.cqwlw.maintenance.mapper.ContractBillingReminderMapper;
import com.cqwlw.maintenance.mapper.ContractReceiptApplyMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.mapper.MessageMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 合同收费临期/逾期站内提醒；只写提醒记录与消息，不改合同或流水状态。 */
@Service
public class ContractBillingReminderSchedule {

    private static final Logger log = LoggerFactory.getLogger(ContractBillingReminderSchedule.class);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

    private final MaintenanceContractMapper contractMapper;
    private final ContractBillingPlanMapper planMapper;
    private final ContractReceiptApplyMapper applyMapper;
    private final ContractBillingReminderMapper reminderMapper;
    private final MessageMapper messageMapper;
    private final BizProjectMapper projectMapper;

    @Value("${app.billing-remind-days:7}")
    private int remindDays = 7;

    public ContractBillingReminderSchedule(MaintenanceContractMapper contractMapper,
                                           ContractBillingPlanMapper planMapper,
                                           ContractReceiptApplyMapper applyMapper,
                                           ContractBillingReminderMapper reminderMapper,
                                           MessageMapper messageMapper,
                                           BizProjectMapper projectMapper) {
        this.contractMapper = contractMapper;
        this.planMapper = planMapper;
        this.applyMapper = applyMapper;
        this.reminderMapper = reminderMapper;
        this.messageMapper = messageMapper;
        this.projectMapper = projectMapper;
    }

    public void setRemindDays(int remindDays) {
        this.remindDays = Math.max(0, remindDays);
    }

    /** 每日 09:05；zone 必须显式指定（同派单/签字提醒的容器 UTC 教训）。 */
    @Scheduled(cron = "0 5 9 * * ?", zone = "Asia/Shanghai")
    @Transactional(rollbackFor = Exception.class)
    public void sweep() {
        int pushed = sweepOnce();
        if (pushed > 0) {
            log.info("合同收费提醒推送: {} 条", pushed);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public int sweepOnce() {
        LocalDate today = LocalDate.now(TimeUtil.ZONE);
        LocalDateTime dayStart = today.atStartOfDay();
        Map<String, BigDecimal> appliedByPlan = new HashMap<>();
        List<ContractReceiptApply> applies = applyMapper.selectList(null);
        if (applies != null) {
            for (ContractReceiptApply a : applies) {
                appliedByPlan.merge(a.planId, a.amount, BigDecimal::add);
            }
        }
        Map<String, MaintenanceContract> contracts = new HashMap<>();
        List<MaintenanceContract> contractRows = contractMapper.selectList(null);
        if (contractRows != null) {
            for (MaintenanceContract c : contractRows) {
                contracts.put(c.id, c);
            }
        }
        Map<String, BizProject> projects = new HashMap<>();
        List<BizProject> projectRows = projectMapper == null ? null : projectMapper.selectList(null);
        if (projectRows != null) {
            for (BizProject p : projectRows) {
                projects.put(p.id, p);
            }
        }

        Set<String> sentToday = new HashSet<>();
        List<ContractBillingReminder> reminders = reminderMapper.selectList(
                new LambdaQueryWrapper<ContractBillingReminder>().ge(ContractBillingReminder::getCreatedAt, dayStart));
        if (reminders != null) {
            for (ContractBillingReminder r : reminders) {
                if (r.planId != null) {
                    sentToday.add(r.contractId + "|" + r.planId);
                }
            }
        }

        int pushed = 0;
        List<ContractBillingPlan> plans = planMapper.selectList(null);
        if (plans == null) {
            return 0;
        }
        for (ContractBillingPlan p : plans) {
            if (p.dueDate == null) {
                continue;
            }
            BigDecimal unpaid = p.amount.subtract(appliedByPlan.getOrDefault(p.id, ZERO)).max(ZERO);
            if (unpaid.compareTo(ZERO) <= 0) {
                continue;
            }
            boolean overdue = p.dueDate.isBefore(today);
            boolean dueSoon = !overdue && !p.dueDate.isAfter(today.plusDays(remindDays));
            if (!overdue && !dueSoon) {
                continue;
            }
            String key = p.contractId + "|" + p.id;
            if (sentToday.contains(key)) {
                continue;
            }
            MaintenanceContract c = contracts.get(p.contractId);
            if (c == null) {
                continue;
            }
            BizProject project = c.projectId == null ? null : projects.get(c.projectId);
            String useUnitId = project != null && project.useUnitId != null && !project.useUnitId.isBlank()
                    ? project.useUnitId : c.useUnitId;
            if (useUnitId == null || useUnitId.isBlank()) {
                continue;
            }

            LocalDateTime now = TimeUtil.now();
            ContractBillingReminder reminder = new ContractBillingReminder();
            reminder.id = Ids.next("br");
            reminder.contractId = p.contractId;
            reminder.planId = p.id;
            reminder.channel = "SITE_MSG";
            reminder.operatorId = "SCHEDULER";
            reminder.createdAt = now;
            reminder.dedupeKey = "DAILY|" + p.contractId + "|" + p.id + "|" + TimeUtil.formatDate(today);
            try {
                reminderMapper.insert(reminder);
            } catch (DuplicateKeyException e) {
                continue;
            }

            Message msg = new Message();
            msg.id = Ids.next("msg");
            msg.useUnitId = useUnitId;
            msg.title = overdue ? "合同欠费提醒" : "合同缴费提醒";
            msg.content = "合同 " + (c.contractNo == null ? c.id : c.contractNo) + " 第 "
                    + (p.periodNo == null ? 1 : p.periodNo) + " 期费用 "
                    + unpaid.setScale(2, RoundingMode.HALF_UP) + " 元"
                    + (overdue ? "已逾期" : "即将到期") + "（到期日 " + TimeUtil.formatDate(p.dueDate)
                    + "），请及时登录使用单位门户查看并缴费。";
            msg.createdAt = now;
            msg.readFlag = false;
            messageMapper.insert(msg);
            sentToday.add(key);
            pushed++;
        }
        return pushed;
    }
}
