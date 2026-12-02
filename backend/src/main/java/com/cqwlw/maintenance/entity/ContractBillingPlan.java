package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@TableName("contract_billing_plan")
public class ContractBillingPlan {
    @TableId
    public String id;
    public String contractId;
    public Integer periodNo;
    public LocalDate periodStart;
    public LocalDate periodEnd;
    public LocalDate dueDate;
    public BigDecimal amount;
    public String status;
}
