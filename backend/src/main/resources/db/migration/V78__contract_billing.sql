-- 合同收费账本：应收计划、收款流水、核销关联与催缴记录。
CREATE TABLE contract_billing_plan (
  id           VARCHAR(32)  NOT NULL PRIMARY KEY,
  contract_id  VARCHAR(32)  NOT NULL COMMENT '合同 id',
  period_no    INT          NOT NULL COMMENT '第几期 1..n',
  period_start DATE         NOT NULL,
  period_end   DATE         NOT NULL,
  due_date     DATE         NOT NULL COMMENT '应收到期日（催缴/逾期判定锚点）',
  amount       DECIMAL(12,2) NOT NULL COMMENT '本期应收',
  status       VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/CLOSED',
  UNIQUE KEY uk_plan (contract_id, period_no),
  KEY idx_plan_due (due_date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同收费计划（期次）';

CREATE TABLE contract_receipt (
  id                 VARCHAR(32)  NOT NULL PRIMARY KEY,
  contract_id        VARCHAR(32)  NOT NULL COMMENT '合同 id',
  amount             DECIMAL(12,2) NOT NULL COMMENT '实收金额（红字冲销为负数）',
  pay_date           DATE         NOT NULL,
  payer              VARCHAR(64)  NULL,
  pay_method         VARCHAR(16)  NULL COMMENT 'TRANSFER/WECHAT/CASH/OTHER',
  voucher_file_id    VARCHAR(32)  NULL COMMENT '收款凭证 fileId',
  operator_id        VARCHAR(32)  NULL COMMENT '登记人',
  remark             VARCHAR(255) NULL,
  void_of_receipt_id VARCHAR(32)  NULL COMMENT '红字冲销对应的原流水 id',
  created_at         DATETIME     NOT NULL,
  KEY idx_receipt_contract (contract_id, pay_date),
  KEY idx_receipt_void (void_of_receipt_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同收款流水（只增不删，错误红字冲销）';

CREATE TABLE contract_receipt_apply (
  id         VARCHAR(32)  NOT NULL PRIMARY KEY,
  receipt_id VARCHAR(32)  NOT NULL COMMENT '收款流水 id',
  plan_id    VARCHAR(32)  NOT NULL COMMENT '被核销的期次 id',
  amount     DECIMAL(12,2) NOT NULL COMMENT '本期核销金额（红字冲销为负）',
  UNIQUE KEY uk_apply (receipt_id, plan_id),
  KEY idx_apply_plan (plan_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='收款↔期次核销关联（一笔实收可拆多期）';

CREATE TABLE contract_billing_reminder (
  id          VARCHAR(32) NOT NULL PRIMARY KEY,
  contract_id VARCHAR(32) NOT NULL,
  plan_id     VARCHAR(32) NULL COMMENT '催的是哪期（空=整体催）',
  channel     VARCHAR(16) NOT NULL COMMENT 'SITE_MSG/SHARE',
  operator_id VARCHAR(32) NOT NULL COMMENT '谁催的',
  created_at  DATETIME    NOT NULL,
  KEY idx_reminder_contract (contract_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同催缴记录（防重复提醒）';
