-- V74: 幂等表按 created_at 定期清理需要索引，避免全表扫描删除。
-- 仅加索引，不改数据；清理逻辑见 IdempotencyService.purgeExpired（保留 7 天且只删已完成行）。
CREATE INDEX idx_idem_created ON idempotency_key (created_at);
