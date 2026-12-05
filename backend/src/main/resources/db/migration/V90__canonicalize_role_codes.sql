-- 员工角色归一为 13 规范码；旧 token 通过 scope_version 递增失效。
UPDATE sys_employee
SET role = CASE role
  WHEN 'ADMIN' THEN 'PLATFORM_ADMIN'
  WHEN 'SYS_ADMIN' THEN 'PLATFORM_ADMIN'
  WHEN 'INSTALL_MANAGER' THEN 'INST_PM'
  WHEN 'INSTALL_CLERK' THEN 'INST_CLERK'
  WHEN 'INSTALL_WORKER' THEN 'INSTALLER'
  WHEN 'MAINT_MANAGER' THEN 'MAINT_MGR'
  WHEN 'WORKER' THEN 'MAINT_TECH'
  WHEN 'ASSISTANT' THEN 'MAINT_TECH'
  WHEN 'UNIT_ADMIN' THEN 'CLIENT_ADMIN'
  ELSE role END,
  scope_version = scope_version + 1
WHERE role IN ('ADMIN','SYS_ADMIN','INSTALL_MANAGER','INSTALL_CLERK','INSTALL_WORKER',
               'MAINT_MANAGER','WORKER','ASSISTANT','UNIT_ADMIN');

-- V36 遗留的 SYS_ADMIN：先删除归一后重复行，再更新。
DELETE ur FROM sys_user_role ur
JOIN sys_user_role keep
  ON keep.user_id = ur.user_id AND keep.user_type = ur.user_type
 AND keep.role_code = 'PLATFORM_ADMIN' AND keep.id <> ur.id
WHERE ur.role_code = 'SYS_ADMIN';

UPDATE sys_user_role SET role_code = 'PLATFORM_ADMIN' WHERE role_code = 'SYS_ADMIN';

DELETE FROM sys_role_scope WHERE role_code = 'SYS_ADMIN';
