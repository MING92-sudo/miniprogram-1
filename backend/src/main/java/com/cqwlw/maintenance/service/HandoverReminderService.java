package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.cqwlw.maintenance.auth.RoleCatalog;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.Employee;
import com.cqwlw.maintenance.entity.HandoverOrder;
import com.cqwlw.maintenance.entity.Message;
import com.cqwlw.maintenance.mapper.EmployeeMapper;
import com.cqwlw.maintenance.mapper.HandoverOrderMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 移交单阶段停留超期提醒：按当前状态找处理角色，24 小时防重。 */
@Service
public class HandoverReminderService {

    private static final Logger log = LoggerFactory.getLogger(HandoverReminderService.class);
    private static final Set<String> FINAL = Set.of("ARCHIVED", "VOIDED");

    private final HandoverOrderMapper orderMapper;
    private final EmployeeMapper employeeMapper;
    private final MessageDeliveryService messageDelivery;
    private final AppProperties props;

    public HandoverReminderService(HandoverOrderMapper orderMapper, EmployeeMapper employeeMapper,
                                   MessageDeliveryService messageDelivery, AppProperties props) {
        this.orderMapper = orderMapper;
        this.employeeMapper = employeeMapper;
        this.messageDelivery = messageDelivery;
        this.props = props;
    }

    @Scheduled(cron = "0 */30 * * * ?", zone = "Asia/Shanghai")
    public int remindStale() {
        LocalDateTime now = TimeUtil.now();
        int days = Math.max(1, props.getHandoverRemindDays());
        LocalDateTime staleBefore = now.minusDays(days);
        LocalDateTime remindCutoff = now.minusHours(24);
        List<Employee> employees = employeeMapper.selectList(null);
        int sent = 0;
        for (HandoverOrder o : orderMapper.selectList(new QueryWrapper<HandoverOrder>()
                .notIn("status", FINAL))) {
            LocalDateTime stageStart = o.reviewedAt == null ? o.createdAt : o.reviewedAt;
            if (stageStart == null || stageStart.isAfter(staleBefore)) {
                continue;
            }
            if (o.lastRemindedAt != null && o.lastRemindedAt.isAfter(remindCutoff)) {
                continue;
            }
            List<String> targets = targets(o, employees);
            if (targets.isEmpty()) {
                continue;
            }
            // 条件更新抢占，多实例/多轮扫描只提醒一次
            UpdateWrapper<HandoverOrder> update = new UpdateWrapper<>();
            update.eq("id", o.id)
                    .and(w -> w.isNull("last_reminded_at").or().lt("last_reminded_at", remindCutoff))
                    .set("last_reminded_at", now);
            if (orderMapper.update(null, update) != 1) {
                continue;
            }
            Message msg = new Message();
            msg.id = Ids.next("msg");
            msg.title = "移交单超时提醒";
            msg.content = "移交单 " + (o.handoverNo == null ? o.id : o.handoverNo)
                    + "（" + (o.projectName == null ? "" : o.projectName) + "）停留在 " + o.status
                    + " 已 " + Duration.between(stageStart, now).toDays() + " 天，请尽快处理。";
            msg.createdAt = now;
            msg.readFlag = false;
            messageDelivery.sendToEmployees(msg, targets);
            sent++;
        }
        if (sent > 0) {
            log.info("移交单超时提醒已发送: {}", sent);
        }
        return sent;
    }

    private static List<String> targets(HandoverOrder o, List<Employee> employees) {
        Set<String> roles = switch (String.valueOf(o.status)) {
            case "PENDING_INST_REVIEW" -> Set.of(RoleCatalog.INST_MGR);
            case "DOC_SUBMITTING" -> Set.of(RoleCatalog.INST_PM, RoleCatalog.INST_CLERK);
            case "INSPECTING" -> Set.of(RoleCatalog.INSTALLER, RoleCatalog.MAINT_TECH);
            case "RECTIFYING" -> Set.of(RoleCatalog.INST_PM, RoleCatalog.INST_CLERK, RoleCatalog.INSTALLER);
            case "PENDING_CONFIRM" -> Set.of(RoleCatalog.MAINT_SUP, RoleCatalog.MAINT_MGR);
            default -> Set.of();
        };
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (o.initiatorId != null && !o.initiatorId.isBlank()) {
            ids.add(o.initiatorId);
        }
        for (Employee e : employees) {
            if (Boolean.FALSE.equals(e.enabled)) {
                continue;
            }
            if (roles.contains(RoleCatalog.canonical(e.role))) {
                ids.add(e.id);
            }
        }
        return new ArrayList<>(ids);
    }
}
