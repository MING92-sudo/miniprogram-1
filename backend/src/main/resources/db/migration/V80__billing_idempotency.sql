-- 收费写入幂等：原流水只允许一次红字冲销，自动提醒按日去重。
ALTER TABLE contract_receipt
  ADD UNIQUE KEY uk_receipt_void (void_of_receipt_id);

ALTER TABLE contract_billing_reminder
  ADD COLUMN dedupe_key VARCHAR(96) NULL COMMENT '自动提醒按日去重键',
  ADD UNIQUE KEY uk_billing_reminder_dedupe (dedupe_key);

-- 历史电梯按唯一使用单位下的唯一项目补归属，补齐 V79 仅按项目名回填的缺口。
UPDATE elevator e
JOIN (SELECT use_unit_id, MIN(id) id FROM biz_project
      WHERE use_unit_id IS NOT NULL GROUP BY use_unit_id HAVING COUNT(*) = 1) p
  ON e.use_unit_id = p.use_unit_id
SET e.project_id = p.id
WHERE e.project_id IS NULL;
