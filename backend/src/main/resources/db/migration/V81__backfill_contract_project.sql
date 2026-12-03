-- V77 只新增 project_id，按项目侧合同引用回填历史合同
UPDATE maintenance_contract c
SET c.project_id = (
  SELECT p.id FROM biz_project p
  WHERE p.contract_id IN (c.id, c.contract_no)
  ORDER BY p.created_at DESC
  LIMIT 1
)
WHERE c.project_id IS NULL
  AND EXISTS (
    SELECT 1 FROM biz_project p
    WHERE p.contract_id IN (c.id, c.contract_no)
  );
