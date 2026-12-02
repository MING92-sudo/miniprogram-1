-- 电梯归属改挂项目 id；project_name 保留兼容旧客户端与展示回退。
ALTER TABLE elevator
  ADD COLUMN project_id VARCHAR(32) NULL COMMENT '所属项目 biz_project.id',
  ADD KEY idx_elevator_project (project_id);

UPDATE elevator e
JOIN (SELECT name, MIN(id) id FROM biz_project GROUP BY name HAVING COUNT(*) = 1) p
  ON e.project_name = p.name
SET e.project_id = p.id
WHERE e.project_id IS NULL AND e.project_name IS NOT NULL AND e.project_name <> '';
