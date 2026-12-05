-- 员工消息按人投递/已读隔离；客户消息继续走 message.use_unit_id 兼容路径。
CREATE TABLE message_recipient (
  id             VARCHAR(64) NOT NULL PRIMARY KEY,
  message_id     VARCHAR(32) NOT NULL,
  principal_type VARCHAR(16) NOT NULL COMMENT 'EMPLOYEE；后续可扩展 UNIT',
  principal_id   VARCHAR(32) NOT NULL,
  read_flag      TINYINT NOT NULL DEFAULT 0,
  read_at        DATETIME NULL,
  created_at     DATETIME NOT NULL,
  UNIQUE KEY uk_message_principal (message_id, principal_type, principal_id),
  KEY idx_principal_unread (principal_type, principal_id, read_flag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='消息收件人与逐人已读状态';

-- 存量员工消息（use_unit_id 为空）按全员广播回填，保证升级后仍可见；新消息由业务方按区域/角色投递。
INSERT IGNORE INTO message_recipient
  (id, message_id, principal_type, principal_id, read_flag, read_at, created_at)
SELECT CONCAT('mr_', SUBSTRING(MD5(CONCAT(m.id, '_', e.id)), 1, 28)),
       m.id, 'EMPLOYEE', e.id, 0, NULL, NOW()
FROM message m
JOIN sys_employee e ON 1 = 1
WHERE m.use_unit_id IS NULL;
