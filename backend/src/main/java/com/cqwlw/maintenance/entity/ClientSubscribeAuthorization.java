package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 客户账号在某类订阅模板上的授权与本地估算的剩余发送次数。 */
@Data
@TableName("client_subscribe_authorization")
public class ClientSubscribeAuthorization {
    @TableId
    public String id;
    public String clientAccountId;
    public String useUnitId;
    /** 模板逻辑键，当前仅 BILLING_REMIND。 */
    public String templateKey;
    public Integer remainingCount;
    /** ACTIVE / EXHAUSTED / DENIED / INVALID */
    public String status;
    public LocalDateTime lastGrantedAt;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;

    public static final String TEMPLATE_BILLING = "BILLING_REMIND";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_EXHAUSTED = "EXHAUSTED";
    public static final String STATUS_DENIED = "DENIED";
    public static final String STATUS_INVALID = "INVALID";

    public boolean usable() {
        return STATUS_ACTIVE.equals(status) && remainingCount != null && remainingCount > 0;
    }
}
