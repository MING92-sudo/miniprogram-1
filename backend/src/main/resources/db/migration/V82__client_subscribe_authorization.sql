-- 合同收费微信订阅消息：客户账号级授权与发送记录扩展（只追加，不改既有列语义）

CREATE TABLE client_subscribe_authorization (
  id                 VARCHAR(32) NOT NULL PRIMARY KEY,
  client_account_id  VARCHAR(32) NOT NULL COMMENT 'client_account.id',
  use_unit_id        VARCHAR(32) NOT NULL COMMENT 'use_unit.id，冗余便于按单位筛选',
  template_key       VARCHAR(32) NOT NULL COMMENT '模板逻辑键，当前仅 BILLING_REMIND',
  remaining_count    INT NOT NULL DEFAULT 0 COMMENT '本地估算的可用发送次数',
  status             VARCHAR(16) NOT NULL COMMENT 'ACTIVE/EXHAUSTED/DENIED/INVALID',
  last_granted_at    DATETIME NULL,
  created_at         DATETIME NOT NULL,
  updated_at         DATETIME NULL,
  UNIQUE KEY uk_sub_auth_account_template (client_account_id, template_key),
  KEY idx_sub_auth_unit (use_unit_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='客户微信订阅消息授权';

ALTER TABLE notify_record
  ADD COLUMN target_client_id VARCHAR(32) NULL COMMENT '客户账号 id',
  ADD COLUMN use_unit_id      VARCHAR(32) NULL COMMENT '目标使用单位',
  ADD COLUMN contract_id      VARCHAR(32) NULL COMMENT '关联合同',
  ADD COLUMN plan_id          VARCHAR(32) NULL COMMENT '关联期次',
  ADD COLUMN error_message    VARCHAR(255) NULL COMMENT '失败/跳过原因（已脱敏）',
  ADD COLUMN biz_key          VARCHAR(96) NULL COMMENT '发送幂等键',
  ADD UNIQUE KEY uk_notify_biz_key (biz_key);
