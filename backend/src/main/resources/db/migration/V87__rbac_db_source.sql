-- 权限数据库事实源：角色目录、能力目录、角色×能力三态授权。
-- 种子由 scripts/generate-permission-seed.js 生成，请勿手改。

CREATE TABLE sys_role (
  role_code      VARCHAR(32)  NOT NULL PRIMARY KEY,
  name           VARCHAR(64)  NOT NULL,
  department     VARCHAR(16)  NULL,
  principal_type VARCHAR(16)  NOT NULL DEFAULT 'EMPLOYEE',
  admin_console  TINYINT      NOT NULL DEFAULT 0,
  parent_role    VARCHAR(32)  NULL,
  builtin        TINYINT      NOT NULL DEFAULT 0,
  status         TINYINT      NOT NULL DEFAULT 1,
  sort           INT          NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色目录：PLATFORM_ADMIN 冻结，其余授权可编辑';

CREATE TABLE sys_capability (
  code   VARCHAR(64) NOT NULL PRIMARY KEY,
  module VARCHAR(32) NOT NULL,
  name   VARCHAR(64) NOT NULL,
  access VARCHAR(8)  NOT NULL,
  sort   INT         NOT NULL DEFAULT 0,
  status TINYINT     NOT NULL DEFAULT 1
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='能力目录';

CREATE TABLE sys_role_capability (
  role_code VARCHAR(32) NOT NULL,
  cap_code  VARCHAR(64) NOT NULL,
  state     VARCHAR(1)  NOT NULL COMMENT 'Y/C；无行=DENY',
  PRIMARY KEY (role_code, cap_code),
  KEY idx_rc_cap (cap_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='角色×能力三态授权';
