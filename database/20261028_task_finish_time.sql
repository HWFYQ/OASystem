-- =============================================================
-- 待办：补完成时间（用于算「按期完成率」）
-- 2026-10-28
-- =============================================================

-- ------------------------------------------------ 1) 加列（可重复执行）
SET @exists = (SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = 'aoa_task'
                  AND column_name = 'task_finish_time');
SET @ddl = IF(@exists = 0,
    'ALTER TABLE `aoa_task` ADD COLUMN `task_finish_time` DATETIME NULL COMMENT ''完成时间：状态进入已完成(32)的时刻；撤销完成时置空'' AFTER `task_end_time`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- ------------------------------------------------ 2) 历史数据不回填
-- 现有 11 条 status_key=32 的任务没有完成时间。
-- 这里刻意不回填：拿 task_end_time 或 NOW() 充数会让「按期完成率」变成假数——
-- 前者把「截止时间」当「完成时间」，后者把「今天」当成「当时」。
-- 前端把这类记录单列为「完成时间未知」，不塞进分母，也不假装它们按期完成。
--
-- 若某天确实要补历史，只能从 aoa_task.extra.comments 里
-- 找 statusId=32 的那条日志时间反推（有日志的才补得上），
-- 这属于数据修复，不该混在功能脚本里自动跑。
SELECT COUNT(*) AS done_without_finish_time
FROM aoa_task WHERE status_key = '32' AND task_finish_time IS NULL;
