-- 移交单阶段超时提醒：记录上次提醒时间，24 小时防重。
ALTER TABLE handover_order
  ADD COLUMN last_reminded_at DATETIME NULL COMMENT '上次超时提醒时间（24h 防重）' AFTER reviewed_at;
