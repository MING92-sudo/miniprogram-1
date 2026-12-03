package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("notify_record")
public class NotifyRecord {
    @TableId
    public String id;
    public String type;
    public String templateId;
    public String targetEmployeeId;
    public String targetRole;
    public String title;
    public String content;
    /** SUBSCRIBE / INBOX */
    public String channel;
    /** SENT / FAILED / PENDING / SKIPPED */
    public String status;
    public LocalDateTime createdAt;
    /** 客户订阅消息维度；员工通知保持 null。 */
    public String targetClientId;
    public String useUnitId;
    public String contractId;
    public String planId;
    public String errorMessage;
    /** 发送幂等键：SUB|contractId|planId|accountId|yyyy-MM-dd */
    public String bizKey;
}
