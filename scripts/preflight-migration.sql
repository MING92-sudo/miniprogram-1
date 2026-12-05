-- 只读预检：V84 给 maintenance_contract.contract_no 加唯一索引前执行。
-- 有任何结果先不要启动后端；按 scripts/fix-duplicate-contract-no.sql 人工订正。
-- 用法：mysql -h<host> -u<user> -p <db> < scripts/preflight-migration.sql

-- 1) 重复合同号
SELECT contract_no, COUNT(*) AS dup_count, GROUP_CONCAT(id ORDER BY id) AS ids
FROM maintenance_contract
WHERE contract_no IS NOT NULL
GROUP BY contract_no
HAVING COUNT(*) > 1;

-- 2) 重复合同是否已被业务引用（决定能否直接删除；建议优先改名而非删除）
SELECT c.id, c.contract_no,
       (SELECT COUNT(*) FROM contract_elevator ce WHERE ce.contract_id = c.id) AS elevator_links,
       (SELECT COUNT(*) FROM contract_billing_plan bp WHERE bp.contract_id = c.id) AS billing_plans,
       (SELECT COUNT(*) FROM contract_receipt cr WHERE cr.contract_id = c.id) AS receipts,
       (SELECT COUNT(*) FROM contract_billing_reminder br WHERE br.contract_id = c.id) AS reminders
FROM maintenance_contract c
WHERE c.contract_no IN (
  SELECT contract_no FROM (
    SELECT contract_no FROM maintenance_contract
    WHERE contract_no IS NOT NULL
    GROUP BY contract_no HAVING COUNT(*) > 1
  ) d
)
ORDER BY c.contract_no, c.id;
