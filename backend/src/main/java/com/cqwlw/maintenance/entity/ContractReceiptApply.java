package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;

@Data
@TableName("contract_receipt_apply")
public class ContractReceiptApply {
    @TableId
    public String id;
    public String receiptId;
    public String planId;
    /** 红字冲销时为负，与收款流水同事务写入。 */
    public BigDecimal amount;
}
