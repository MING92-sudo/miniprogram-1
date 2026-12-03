-- 部署前先执行以下查询；有结果需人工订正后再上线
-- SELECT contract_no, COUNT(*) FROM maintenance_contract
-- GROUP BY contract_no HAVING COUNT(*) > 1;
ALTER TABLE maintenance_contract
  ADD UNIQUE KEY uk_contract_no (contract_no);
