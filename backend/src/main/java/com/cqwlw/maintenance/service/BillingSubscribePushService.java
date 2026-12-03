package com.cqwlw.maintenance.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cqwlw.maintenance.common.Ids;
import com.cqwlw.maintenance.config.AppProperties;
import com.cqwlw.maintenance.entity.BizProject;
import com.cqwlw.maintenance.entity.ClientAccount;
import com.cqwlw.maintenance.entity.ClientSubscribeAuthorization;
import com.cqwlw.maintenance.entity.MaintenanceContract;
import com.cqwlw.maintenance.entity.NotifyRecord;
import com.cqwlw.maintenance.entity.UseUnit;
import com.cqwlw.maintenance.mapper.BizProjectMapper;
import com.cqwlw.maintenance.mapper.ClientAccountMapper;
import com.cqwlw.maintenance.mapper.ClientSubscribeAuthorizationMapper;
import com.cqwlw.maintenance.mapper.MaintenanceContractMapper;
import com.cqwlw.maintenance.mapper.NotifyRecordMapper;
import com.cqwlw.maintenance.mapper.UseUnitMapper;
import com.cqwlw.maintenance.util.TimeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 合同收费订阅消息编排：解析接收人、幂等落记录、逐账号发送；单个账号失败不影响其余账号。 */
@Service
public class BillingSubscribePushService {

    private static final Logger log = LoggerFactory.getLogger(BillingSubscribePushService.class);
    private static final int THING_MAX = 20;
    /** 微信模板字段名：按实际申请到的模板调整。 */
    static final String FIELD_CUSTOMER = "thing5";
    static final String FIELD_PROJECT = "thing6";
    static final String FIELD_AMOUNT = "amount7";
    static final String FIELD_TYPE = "short_thing3";
    static final String FIELD_TIP = "thing4";

    private final AppProperties props;
    private final ClientAccountMapper clientAccountMapper;
    private final ClientSubscribeAuthorizationMapper authMapper;
    private final NotifyRecordMapper notifyRecordMapper;
    private final WxSubscribeMessageClient wxClient;
    private final MaintenanceContractMapper contractMapper;
    private final BizProjectMapper projectMapper;
    private final UseUnitMapper useUnitMapper;

    public BillingSubscribePushService(AppProperties props,
                                       ClientAccountMapper clientAccountMapper,
                                       ClientSubscribeAuthorizationMapper authMapper,
                                       NotifyRecordMapper notifyRecordMapper,
                                       WxSubscribeMessageClient wxClient,
                                       MaintenanceContractMapper contractMapper,
                                       BizProjectMapper projectMapper,
                                       UseUnitMapper useUnitMapper) {
        this.props = props;
        this.clientAccountMapper = clientAccountMapper;
        this.authMapper = authMapper;
        this.notifyRecordMapper = notifyRecordMapper;
        this.wxClient = wxClient;
        this.contractMapper = contractMapper;
        this.projectMapper = projectMapper;
        this.useUnitMapper = useUnitMapper;
    }

    /**
     * 向使用单位下已授权的客户账号发送一条提醒。
     *
     * @return 实际发送成功的账号数；失败只记录，不抛业务异常
     */
    public int pushForReminder(String contractId, String planId, String useUnitId,
                               String title, String content, String amountText, LocalDateTime triggerAt) {
        if (useUnitId == null || useUnitId.isBlank()) {
            return 0;
        }
        MaintenanceContract contract = contractMapper.selectById(contractId);
        BizProject project = contract != null && contract.projectId != null
                ? projectMapper.selectById(contract.projectId) : null;
        String customerName = customerName(useUnitId, project);
        String projectName = projectName(contract, project);
        List<ClientAccount> accounts = clientAccountMapper.selectList(
                new LambdaQueryWrapper<ClientAccount>()
                        .eq(ClientAccount::getUseUnitId, useUnitId)
                        .eq(ClientAccount::getStatus, ClientAccount.STATUS_ACTIVE)
                        .eq(ClientAccount::getEnabled, 1));
        if (accounts == null || accounts.isEmpty()) {
            return 0;
        }
        int sent = 0;
        for (ClientAccount account : accounts) {
            if (account.openid == null || account.openid.isBlank()) {
                recordSkipped(contractId, planId, useUnitId, account, title, content, triggerAt,
                        "账号未绑定微信");
                continue;
            }
            ClientSubscribeAuthorization auth = usableAuthorization(account.id);
            if (auth == null) {
                recordSkipped(contractId, planId, useUnitId, account, title, content, triggerAt,
                        "未授权或授权已用完");
                continue;
            }
            String bizKey = bizKey(contractId, planId, account.id, triggerAt.toLocalDate());
            NotifyRecord record = pending(contractId, planId, useUnitId, account, title, content, bizKey);
            try {
                notifyRecordMapper.insert(record);
            } catch (DuplicateKeyException e) {
                continue;
            }
            try {
                WxSubscribeMessageClient.SendResult result =
                        wxClient.send(account.openid, fields(customerName, projectName, amountText));
                if (result.sent()) {
                    markSent(record);
                    consume(auth);
                    sent++;
                } else if (result.invalidGrant()) {
                    markFailed(record, result.errorMessage());
                    invalidate(auth);
                } else if ("SKIPPED".equals(result.status())) {
                    markSkipped(record, result.errorMessage());
                } else {
                    markFailed(record, result.errorMessage());
                }
            } catch (RuntimeException e) {
                markFailed(record, "发送异常");
            }
        }
        return sent;
    }

    private ClientSubscribeAuthorization usableAuthorization(String accountId) {
        return authMapper.selectOne(new LambdaQueryWrapper<ClientSubscribeAuthorization>()
                .eq(ClientSubscribeAuthorization::getClientAccountId, accountId)
                .eq(ClientSubscribeAuthorization::getTemplateKey,
                        ClientSubscribeAuthorization.TEMPLATE_BILLING)
                .eq(ClientSubscribeAuthorization::getStatus, ClientSubscribeAuthorization.STATUS_ACTIVE)
                .gt(ClientSubscribeAuthorization::getRemainingCount, 0)
                .last("LIMIT 1"));
    }

    private NotifyRecord pending(String contractId, String planId, String useUnitId,
                                 ClientAccount account, String title, String content, String bizKey) {
        NotifyRecord record = new NotifyRecord();
        record.id = Ids.next("nt");
        record.type = "BILLING_REMIND";
        record.channel = "SUBSCRIBE";
        record.templateId = props.getWxSubscribeBillingTemplateId();
        record.targetClientId = account.id;
        record.useUnitId = useUnitId;
        record.contractId = contractId;
        record.planId = planId;
        record.title = title == null ? "" : title;
        record.content = content == null ? "" : content;
        record.status = "PENDING";
        record.bizKey = bizKey;
        record.createdAt = TimeUtil.now();
        return record;
    }

    private void markSent(NotifyRecord record) {
        record.status = "SENT";
        record.errorMessage = null;
        notifyRecordMapper.updateById(record);
    }

    private void markFailed(NotifyRecord record, String reason) {
        record.status = "FAILED";
        record.errorMessage = truncate(reason, 255);
        notifyRecordMapper.updateById(record);
    }

    private void markSkipped(NotifyRecord record, String reason) {
        record.status = "SKIPPED";
        record.errorMessage = truncate(reason, 255);
        notifyRecordMapper.updateById(record);
    }

    private void recordSkipped(String contractId, String planId, String useUnitId,
                               ClientAccount account, String title, String content,
                               LocalDateTime triggerAt, String reason) {
        // 跳过记录使用独立键，避免占用当天 SUB 发送幂等键
        String skipKey = "SKIP|" + contractId + "|" + (planId == null ? "" : planId) + "|"
                + account.id + "|" + TimeUtil.formatDate(triggerAt.toLocalDate());
        NotifyRecord record = pending(contractId, planId, useUnitId, account, title, content, skipKey);
        record.status = "SKIPPED";
        record.errorMessage = reason;
        try {
            notifyRecordMapper.insert(record);
        } catch (DuplicateKeyException e) {
            // 当日已记录过该账号，跳过
        }
    }

    private void consume(ClientSubscribeAuthorization auth) {
        int remaining = auth.remainingCount == null ? 0 : auth.remainingCount;
        auth.remainingCount = Math.max(0, remaining - 1);
        auth.status = auth.remainingCount == 0
                ? ClientSubscribeAuthorization.STATUS_EXHAUSTED
                : ClientSubscribeAuthorization.STATUS_ACTIVE;
        auth.updatedAt = TimeUtil.now();
        authMapper.updateById(auth);
    }

    private void invalidate(ClientSubscribeAuthorization auth) {
        auth.status = ClientSubscribeAuthorization.STATUS_INVALID;
        auth.remainingCount = 0;
        auth.updatedAt = TimeUtil.now();
        authMapper.updateById(auth);
    }

    static Map<String, String> fields(String customerName, String projectName, String amountText) {
        Map<String, String> data = new LinkedHashMap<>();
        data.put(FIELD_CUSTOMER, truncate(customerName, THING_MAX));
        data.put(FIELD_PROJECT, truncate(projectName, THING_MAX));
        data.put(FIELD_AMOUNT, amountText == null || amountText.isBlank() ? "0元" : amountText);
        data.put(FIELD_TYPE, "电梯维保");
        data.put(FIELD_TIP, "请及时登录使用单位门户查看并缴费");
        return data;
    }

    private String customerName(String useUnitId, BizProject project) {
        String unitId = project != null && project.useUnitId != null && !project.useUnitId.isBlank()
                ? project.useUnitId : useUnitId;
        UseUnit unit = unitId == null ? null : useUnitMapper.selectById(unitId);
        return unit != null && unit.unitName != null && !unit.unitName.isBlank()
                ? unit.unitName : "使用单位";
    }

    private static String projectName(MaintenanceContract contract, BizProject project) {
        if (project != null && project.name != null && !project.name.isBlank()) {
            return project.name;
        }
        return contract != null && contract.contractNo != null && !contract.contractNo.isBlank()
                ? contract.contractNo : "维保项目";
    }

    static String bizKey(String contractId, String planId, String accountId, LocalDate date) {
        return "SUB|" + contractId + "|" + (planId == null ? "" : planId) + "|"
                + accountId + "|" + TimeUtil.formatDate(date);
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
