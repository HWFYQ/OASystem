-- ============================================================================
-- 研发链路打通（20261102）：任务 ↔ 阶段 / 缺陷 / 产出物
--   1) rdm_project_task.stage_id  任务挂生命周期阶段（产出物按它归属阶段）
--   2) rdm_bug.task_id            缺陷挂产生它的任务（强关联，便于按任务过滤统计）
--   3) 索引：idx_task_stage / idx_bug_task
--   4) 历史数据回填：
--      - 缺陷：按同项目同需求，若需求只对应一个任务则回填（保守，只填唯一命中）
--      - 任务阶段：阶段名与任务阶段行同名时回填（task_type='STAGE' 的父任务名 = 阶段名）
-- 说明：加列统一走 add_col_if_missing 存储过程，脚本可重复执行。
-- 执行：mysql -uroot -p123456 -D oasys -e "source <本文件绝对路径>"
-- ============================================================================

-- ---------------------------------------------------------------- 0) 备份
CREATE TABLE IF NOT EXISTS bak_rdm_project_task_20261102 AS SELECT * FROM rdm_project_task;
CREATE TABLE IF NOT EXISTS bak_rdm_bug_20261102 AS SELECT * FROM rdm_bug;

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

DROP PROCEDURE IF EXISTS add_idx_if_missing;
DELIMITER $$
CREATE PROCEDURE add_idx_if_missing(IN p_table VARCHAR(64), IN p_idx VARCHAR(64), IN p_ddl VARCHAR(500))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.STATISTICS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND INDEX_NAME = p_idx) THEN
    SET @ddl = CONCAT('ALTER TABLE ', p_table, ' ADD INDEX ', p_ddl);
    PREPARE st FROM @ddl;
    EXECUTE st;
    DEALLOCATE PREPARE st;
  END IF;
END$$
DELIMITER ;

-- ---------------------------------------------------------------- 1) 任务挂阶段
CALL add_col_if_missing('rdm_project_task', 'stage_id',
  "stage_id BIGINT NULL COMMENT '所属生命周期阶段 rdm_stage.stage_id（产出物按它归到阶段清单）' AFTER parent_id");
CALL add_idx_if_missing('rdm_project_task', 'idx_task_stage', 'idx_task_stage (stage_id)');

-- ---------------------------------------------------------------- 2) 缺陷挂任务
CALL add_col_if_missing('rdm_bug', 'task_id',
  "task_id BIGINT NULL COMMENT '产生该缺陷的任务 rdm_project_task.task_id' AFTER requirement_id");
CALL add_idx_if_missing('rdm_bug', 'idx_bug_task', 'idx_bug_task (task_id)');

-- ---------------------------------------------------------------- 2.5) 产出物允许"未归属阶段"
-- 从任务登记的产出物，若任务还没挂阶段，不能因为 NOT NULL 就存不进去——
-- 存下来但阶段为空，比"交不上去"好：提交人在「我的交付物」里始终看得到
ALTER TABLE rdm_deliverable MODIFY COLUMN stage_id BIGINT NULL COMMENT '所属阶段 rdm_stage.stage_id（从任务登记且任务未挂阶段时为空）';
-- 3.1 任务阶段：父任务（task_type='STAGE'）名称与生命周期阶段名一致时，子任务随父归到该阶段
UPDATE rdm_project_task t
  JOIN rdm_project_task p ON p.task_id = t.parent_id AND p.task_type = 'STAGE'
  JOIN rdm_stage s ON s.project_id = t.project_id AND s.stage_name = p.task_name
   SET t.stage_id = s.stage_id
 WHERE t.stage_id IS NULL;

-- 3.2 阶段行本身（task_type='STAGE'）也挂到同名阶段
UPDATE rdm_project_task t
  JOIN rdm_stage s ON s.project_id = t.project_id AND s.stage_name = t.task_name
   SET t.stage_id = s.stage_id
 WHERE t.stage_id IS NULL AND t.task_type = 'STAGE';

-- 3.3 缺陷：同项目同需求，且该需求只被唯一一个任务引用时，回填这条唯一任务
UPDATE rdm_bug b
  JOIN (
    SELECT t.requirement_id, MIN(t.task_id) AS task_id
      FROM rdm_project_task t
     WHERE t.requirement_id IS NOT NULL
     GROUP BY t.requirement_id
    HAVING COUNT(*) = 1
  ) x ON x.requirement_id = b.requirement_id
   SET b.task_id = x.task_id
 WHERE b.task_id IS NULL AND b.requirement_id IS NOT NULL;

-- ---------------------------------------------------------------- 4) 追溯链补齐（需求→任务）
-- 已有 requirement_id 的任务，补一条 REQ→TASK(DECOMPOSE)，与 REQ→DESIGN/REQ→MR 同一套
INSERT IGNORE INTO rdm_trace_link (project_id, source_type, source_id, target_type, target_id, link_type, create_by)
SELECT t.project_id, 'REQ', t.requirement_id, 'TASK', t.task_id, 'DECOMPOSE', t.create_by
  FROM rdm_project_task t
 WHERE t.requirement_id IS NOT NULL;

-- ---------------------------------------------------------------- 5) 产出物来源任务（biz_type='TASK' 已有字段，无需加列）
-- 已登记且能推断来源的产出物不回填（biz_id 需要明确任务，猜不出来就留空，前端显示"直接登记"）
