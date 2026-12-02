package com.cqwlw.maintenance.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("contract_receipt")
public class ContractReceipt {
    @TableId
    public String id;
    public String contractId;
    /** 红字冲销为负数；原流水不修改不删除。 */
    public BigDecimal amount;
    public LocalDate payDate;
    public String payer;
    public String payMethod;
    public String voucherFileId;
    public String operatorId;
    public String remark;
    public String voidOfReceiptId;
    public LocalDateTime createdAt;
}
