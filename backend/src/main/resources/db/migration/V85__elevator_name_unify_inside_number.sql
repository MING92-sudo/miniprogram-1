-- 电梯名称统一口径：elevator_name 不是 2.6 上报字段，恒等于单位内编号（兜底电梯编码）
-- 旧数据存在三类不一致：建梯时写入小区名称、移交归档承接自由文本、留空；一次性刷齐
UPDATE elevator SET elevator_name = inside_number
WHERE inside_number IS NOT NULL AND inside_number <> ''
  AND (elevator_name IS NULL OR elevator_name <> inside_number);

UPDATE elevator SET elevator_name = elevator_code
WHERE (inside_number IS NULL OR inside_number = '')
  AND elevator_code IS NOT NULL AND elevator_code <> ''
  AND (elevator_name IS NULL OR elevator_name = '' OR elevator_name <> elevator_code);

-- 移交单快照同名口径（起草端已锁定 elevatorName=insideNumber，旧单据一并刷齐）
UPDATE handover_order SET elevator_name = inside_number
WHERE inside_number IS NOT NULL AND inside_number <> ''
  AND (elevator_name IS NULL OR elevator_name <> inside_number);
