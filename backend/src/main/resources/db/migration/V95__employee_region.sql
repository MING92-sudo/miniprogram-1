-- 员工多区域归属：关联表为唯一事实源；sys_employee.region_id 仅保留回滚兜底。
CREATE TABLE sys_employee_region (
  employee_id VARCHAR(32) NOT NULL,
  region_id   VARCHAR(64) NOT NULL,
  PRIMARY KEY (employee_id, region_id),
  KEY idx_employee_region_region (region_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci;

INSERT IGNORE INTO sys_employee_region (employee_id, region_id)
SELECT id, region_id FROM sys_employee
WHERE region_id IS NOT NULL AND region_id <> '';
