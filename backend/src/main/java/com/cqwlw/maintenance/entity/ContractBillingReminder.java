package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("contract_billing_reminder")
public class ContractBillingReminder {
    @TableId
    public String id;
    public String contractId;
    public String planId;
    public String channel;
    public String operatorId;
    public LocalDateTime createdAt;
    public String dedupeKey;
}
