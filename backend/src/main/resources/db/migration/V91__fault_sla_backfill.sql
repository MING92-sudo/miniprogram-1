-- 急修 SLA：创建时写入 sla_minutes/deadline（代码侧同步），此处回填存量数据。
-- 历史单只回填期限，不触发升级：scanEscalation 以 fault_sla_enforce_from 为界，只升级迁移后新建的单。
UPDATE fault
SET sla_minutes = CASE
  WHEN fault_type LIKE '%困人%' THEN 30
  ELSE 240
END
WHERE sla_minutes IS NULL;

UPDATE fault
SET deadline = DATE_ADD(created_at, INTERVAL COALESCE(sla_minutes, 240) MINUTE)
WHERE deadline IS NULL AND created_at IS NOT NULL;

INSERT INTO sys_config (id, cfg_key, cfg_value, updated_by, updated_at)
SELECT 'cfg_fault_sla_enforce_from', 'fault_sla_enforce_from',
       DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s'), 'system', NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE cfg_key = 'fault_sla_enforce_from');
