-- 文件留存：4 年保留期元数据；到期只做报告，默认不自动删除（证据文件不可误删）。
ALTER TABLE app_file
  ADD COLUMN retention_until DATETIME NULL COMMENT '保留至（默认 created_at + 4 年）' AFTER created_at;

UPDATE app_file
SET retention_until = DATE_ADD(created_at, INTERVAL 4 YEAR)
WHERE retention_until IS NULL;
