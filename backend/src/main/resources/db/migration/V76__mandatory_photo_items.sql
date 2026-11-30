-- V76: 必拍检查项（轿顶 / 驱动主机 / 轿内显示、指令按钮(、IC卡系统) / 层门门锁电气触点 / 底坑环境）
-- 仅置 photoRequired，不改 isKey（这些不是 TSG 关键项）；保存与签退无照片一律 422，NA 除外。
-- 同步 checklist_template.payload（ChecklistService 以 payload 原文生成新工单检查项）。
UPDATE checklist_template
SET photo_required = 1,
    payload = JSON_SET(payload, '$.photoRequired', CAST('true' AS JSON)),
    updated_at = NOW()
WHERE name IN ('轿顶', '驱动主机', '层门门锁电气触点', '底坑环境', '底坑')
   OR name LIKE '轿内显示、指令按钮%';
