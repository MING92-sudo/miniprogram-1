-- 客户评价：CLIENT_ADMIN / CLIENT_SIGNER 获得 client:evaluate（此前仅 PLATFORM_ADMIN）
INSERT INTO sys_role_capability (role_code, cap_code, state) VALUES
  ('CLIENT_ADMIN', 'client:evaluate', 'Y'),
  ('CLIENT_SIGNER', 'client:evaluate', 'Y')
ON DUPLICATE KEY UPDATE state = 'Y';
