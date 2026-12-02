-- 签约单元从电梯切换为项目；use_unit_id 保留为签约时的项目单位快照。
ALTER TABLE maintenance_contract
  ADD COLUMN project_id VARCHAR(32) NULL COMMENT '所属项目 biz_project.id',
  ADD KEY idx_contract_project (project_id);
