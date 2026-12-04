-- 权限快照版本：管理端写授权时递增，后端每 10s 比对并重载。
INSERT IGNORE INTO sys_config (id, cfg_key, cfg_value, updated_by, updated_at)
VALUES ('cfg_permission_version', 'permission.version', '1', 'system', NOW());
