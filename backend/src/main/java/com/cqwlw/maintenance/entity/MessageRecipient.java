package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 消息收件人：员工消息按人投递、已读按人隔离；客户消息继续使用 use_unit_id 兼容。 */
@TableName("message_recipient")
@Data
public class MessageRecipient {
    @TableId
    public String id;
    public String messageId;
    public String principalType;
    public String principalId;
    public Boolean readFlag;
    public LocalDateTime readAt;
    public LocalDateTime createdAt;
}
