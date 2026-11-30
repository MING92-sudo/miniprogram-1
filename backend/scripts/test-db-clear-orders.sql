-- ============================================================================
-- 一次性测试数据清理：清除派单/工单及关联数据（测试环境专用，生产禁用）
-- 范围：工单域 + 维保记录 + 派单计划 + 上报日志 + 通知/留痕
-- 保留主数据：员工/角色/区域/电梯/使用单位/合同/模板/账号/公司档案
-- 用法：mysql -h<host> -u<user> -p maintenance < test-db-clear-orders.sql
-- ============================================================================

-- 工单域（子表先行；库内无外键约束，顺序仅为可读性）
DELETE FROM maintain_record;   -- 维保记录（含客户签字状态、上报快照）
DELETE FROM reg_upload_log;    -- 监管平台 2.6/2.8 上报日志
DELETE FROM plan_delay;        -- 派单计划延期审批
DELETE FROM maintain_plan;     -- 派单计划（下一次派单任务按基线重新生成）
DELETE FROM work_order;        -- 工单（检查项/签到签退留痕均在工单 JSON 内）

-- 通知与留痕（测试库整体重置；如需保留历史请注释对应行）
DELETE FROM message;           -- 站内消息（多为工单/签字通知）
DELETE FROM notify_record;     -- 订阅消息发送记录
DELETE FROM sys_audit_log;     -- 审计日志（含工单操作留痕）
DELETE FROM idempotency_key;   -- 幂等键（签退/签字重试键，清空防旧键冲突）

-- 说明：
-- 1. 电梯档案的 last_maintenance_at / next_maintenance_date 不回退，
--    派单定时任务会以建档基线重新生成 maintain_plan 并派新单。
-- 2. app_file 中工单照片/签名成为孤儿文件，测试环境无需清理。
-- 3. 报修(fault)/急修/救援/移交/巡检等独立业务数据不动。
