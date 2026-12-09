-- ============================================================================
-- 任务进度机制改造（20261102）：自评 + 客观约束 + 加权汇总
--   1) rdm_project_task.manual_progress   人工自评原值（登记值，不直接生效）
--   2) rdm_project_task.progress_source   MANUAL 自评 / ROLLUP 子任务汇总 / LIMITED 被卡住
--   3) rdm_project_task.progress_note     进度来源说明 / 被压原因（前端可解释）
--   4) rdm_project.task_done_need_dlv     项目开关：任务 100% 需至少一件产出物审批通过
--   5) 历史数据回填：现有 progress 视为自评值，来源统一记 MANUAL
-- 说明：加列走 add_col_if_missing，脚本可重复执行。
-- 执行：mysql -uroot -p123456 -D oasys -e "source <本文件绝对路径>"
-- ============================================================================

CREATE TABLE IF NOT EXISTS bak_rdm_project_task_20261102_p AS SELECT * FROM rdm_project_task;

DROP PROCEDURE IF EXISTS add_col_if_missing;
DELIMITER $$
CREATE PROCEDURE add_col_if_missing(IN p_table VARCHAR(64), IN p_col VARCHAR(64), IN p_ddl VARCHAR(500))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_col) THEN
    SET @ddl = CONCAT('ALTER TABLE ', p_table, ' ADD COLUMN ', p_ddl);
    PREPARE st FROM @ddl;
    EXECUTE st;
    DEALLOCATE PREPARE st;
  END IF;
END$$
DELIMITER ;

-- ---------------------------------------------------------------- 1) 任务三列
CALL add_col_if_missing('rdm_project_task', 'manual_progress',
  "manual_progress DECIMAL(5,2) NULL COMMENT '人工自评进度（登记值，生效前要过客观约束）' AFTER progress");
CALL add_col_if_missing('rdm_project_task', 'progress_source',
  "progress_source VARCHAR(20) DEFAULT 'MANUAL' COMMENT '进度来源: MANUAL 自评 / ROLLUP 子任务加权汇总 / LIMITED 被客观约束压住' AFTER manual_progress");
CALL add_col_if_missing('rdm_project_task', 'progress_note',
  "progress_note VARCHAR(200) NULL COMMENT '进度来源说明 / 被压原因（如 2 个缺陷未闭环，上限 90%）' AFTER progress_source");

-- ---------------------------------------------------------------- 2) 项目开关
-- 默认开启：完工要有交付证据；纯事务性项目（无产出物）可在项目信息里关掉
CALL add_col_if_missing('rdm_project', 'task_done_need_dlv',
  "task_done_need_dlv TINYINT DEFAULT 1 COMMENT '任务标 100% 需至少一件产出物审批通过（1 强制 / 0 不卡）'");

-- ---------------------------------------------------------------- 3) 回填
UPDATE rdm_project_task SET manual_progress = progress WHERE manual_progress IS NULL;
UPDATE rdm_project_task SET progress_source = 'MANUAL'
 WHERE progress_source IS NULL OR progress_source = '';
UPDATE rdm_project SET task_done_need_dlv = 1 WHERE task_done_need_dlv IS NULL;
