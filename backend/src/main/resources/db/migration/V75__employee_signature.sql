-- V75: 员工电子签名随账号走（管理端上传，签退时按平台人员 ID 自动套用到维保记录签字位）。
-- 只存 fileId 不带签名 URL，读路径经 FileStorageService 重签（同 V23 口径）。
ALTER TABLE sys_employee
    ADD COLUMN signature_file_id VARCHAR(64) NULL COMMENT '员工电子签名 fileId（管理端上传）' AFTER bind_status,
    ADD COLUMN signature_uploaded_at DATETIME NULL COMMENT '电子签名上传时间' AFTER signature_file_id;
