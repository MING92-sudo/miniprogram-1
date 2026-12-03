ALTER TABLE maintenance_contract
  ADD COLUMN terminate_date DATE NULL COMMENT '提前终止生效日',
  ADD COLUMN terminate_reason VARCHAR(255) NULL COMMENT '终止原因',
  ADD COLUMN terminated_by VARCHAR(32) NULL COMMENT '终止操作人',
  ADD COLUMN terminated_at DATETIME NULL COMMENT '终止操作时间',
  ADD COLUMN updated_at DATETIME NULL COMMENT '最近修改时间',
  ADD COLUMN remark VARCHAR(255) NULL COMMENT '合同备注';
