-- 人工订正重复合同号（V84 唯一索引前置条件）。执行前先跑 scripts/preflight-migration.sql。
-- 优先“改名保留”，不要直接删除有电梯/收费/催缴引用的合同；确认为测试数据后再删除。
-- 用法：mysql -h<host> -u<user> -p <db> < scripts/fix-duplicate-contract-no.sql

-- 步骤 1：确认重复组（与预检一致）
SELECT contract_no, COUNT(*) AS dup_count, GROUP_CONCAT(id ORDER BY id) AS ids
FROM maintenance_contract
WHERE contract_no IS NOT NULL
GROUP BY contract_no
HAVING COUNT(*) > 1;

-- 步骤 2：把每组中“保留 id 之外”的记录改成唯一号。
-- 先按下述 SELECT 人工确认 keep_id 与 rename_ids，再执行 UPDATE。
-- 规则：原合同号最多保留 55 字符 + '-DUP-' + 4 位 id 后缀 = 64 字符（列宽 varchar(64)）。
--
-- SELECT contract_no,
--        MIN(id) AS keep_id,
--        GROUP_CONCAT(id ORDER BY id) AS all_ids
-- FROM maintenance_contract
-- WHERE contract_no IS NOT NULL
-- GROUP BY contract_no HAVING COUNT(*) > 1;
--
-- UPDATE maintenance_contract
-- SET contract_no = CONCAT(LEFT(contract_no, 55), '-DUP-', RIGHT(id, 4))
-- WHERE id IN ('<rename_id_1>', '<rename_id_2>');
--
-- 执行后必须复查：
SELECT contract_no, COUNT(*) AS dup_count
FROM maintenance_contract
WHERE contract_no IS NOT NULL
GROUP BY contract_no
HAVING COUNT(*) > 1;

-- 步骤 3：如果确认某条是纯 E2E 测试数据且无任何子表引用，才允许删除：
-- DELETE FROM maintenance_contract WHERE id = '<e2e_contract_id>';
