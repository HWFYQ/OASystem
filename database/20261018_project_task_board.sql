-- ============================================================================
-- 项目任务看板 (20261018) — 仿 RuoYi 项目任务: WBS 树 + 执行明细 + 进度履历
--   1) rdm_project_task 扩展字段: 指派人/预估工时/附件/归档
--   2) 新表: rdm_task_progress_log 任务进度履历
--   3) 菜单: 任务管理 下新增「项目任务」/task/project-tasks (不新增一级导航)
--   4) 演示数据: 研发项目1 执行明细 + 进度履历
-- 幂等: 可重复执行
-- ============================================================================

-- ------------------------------------------------- 1) rdm_project_task 扩展字段
SET @has = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_project_task' AND column_name = 'assigner_id');
SET @ddl = IF(@has = 0, "
  ALTER TABLE rdm_project_task
    ADD COLUMN assigner_id     BIGINT NULL COMMENT '指派人 aoa_user' AFTER owner_id,
    ADD COLUMN estimated_hours DECIMAL(6,1) NULL COMMENT '预估工时(h)' AFTER assigner_id,
    ADD COLUMN actual_cost     DECIMAL(12,2) NULL COMMENT '实际成本(元)' AFTER estimated_hours,
    ADD COLUMN attachments     TEXT NULL COMMENT '附件JSON [{fileId,fileName}]' AFTER description,
    ADD COLUMN archived        TINYINT NOT NULL DEFAULT 0 COMMENT '1已归档 0未归档' AFTER attachments", 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- ------------------------------------------------- 2) 任务进度履历表
CREATE TABLE IF NOT EXISTS rdm_task_progress_log (
  log_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  task_id     BIGINT NOT NULL COMMENT '任务 rdm_project_task.task_id',
  project_id  BIGINT NOT NULL COMMENT '所属项目',
  progress    DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '更新后进度 0-100',
  hours       DECIMAL(6,1) NULL COMMENT '本次耗工时(h)',
  remark      VARCHAR(500) NULL COMMENT '工作说明',
  create_by   BIGINT NULL COMMENT '填报人',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_tpl_task (task_id),
  KEY idx_tpl_proj (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='任务进度履历';

-- ------------------------------------------------- 3) 菜单: 任务管理 -> 项目任务（子菜单, 不新增一级导航）
SET @mid = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/task/project-tasks' LIMIT 1);
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '项目任务', 'List', '/task/project-tasks', 5, 3, 2, 'C', 'true', 'task:project'
WHERE @mid IS NULL;
SET @mid = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/task/project-tasks' LIMIT 1);

-- 授权: 菜单可见性由 aoa_role_.menu_ids JSON 控制(JSON数字数组)。
-- 为已拥有任务管理(5)/发布任务(20)/接收任务(21)任一菜单的角色追加新菜单。
-- 注意: JSON_CONTAINS 可匹配数字元素; JSON_SEARCH 只能搜字符串, 勿用于本表。
UPDATE aoa_role_ r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', CAST(@mid AS UNSIGNED))
WHERE (JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '5')
    OR JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '20')
    OR JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '21'))
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@mid AS CHAR));

-- ------------------------------------------------- 4) 演示数据: 研发项目1 的执行明细
DELETE FROM rdm_task_progress_log WHERE task_id IN (
  SELECT task_id FROM (SELECT task_id FROM rdm_project_task WHERE project_id = 1
    AND task_name IN ('待办中心接口开发','流程引擎性能优化','文档预览组件联调')) x);
DELETE FROM rdm_project_task WHERE project_id = 1
  AND task_name IN ('待办中心接口开发','流程引擎性能优化','文档预览组件联调');

SET @stage = (SELECT task_id FROM rdm_project_task WHERE project_id = 1 AND task_name = '研发实施阶段' LIMIT 1);

INSERT INTO rdm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress,
                              owner_id, assigner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by) VALUES
  (1, @stage, 'TASK', '待办中心接口开发',   'MEDIUM', 'IN_PROGRESS', 37.5, 73, 67, 16.0, '2026-09-15', '2026-10-15', 1, '统一待办中心聚合查询接口开发与联调', 67),
  (1, @stage, 'TASK', '流程引擎性能优化',   'HIGH',   'DONE',        100,  73, 67, 8.0,  '2026-09-01', '2026-09-12', 2, '审批链查询与流转性能优化', 67),
  (1, @stage, 'TASK', '文档预览组件联调',   'MEDIUM', 'NOT_STARTED', 0,    74, 67, 12.0, '2026-10-10', '2026-10-25', 3, 'PDF/Office 在线预览组件联调', 67);

SET @t1 = (SELECT task_id FROM rdm_project_task WHERE project_id = 1 AND task_name = '待办中心接口开发' LIMIT 1);
DELETE FROM rdm_task_progress_log WHERE task_id = @t1;
INSERT INTO rdm_task_progress_log (task_id, project_id, progress, hours, remark, create_by) VALUES
  (@t1, 1, 12.5, 2.0, '梳理待办数据源与接口清单', 73),
  (@t1, 1, 25.0, 2.0, '待办聚合查询接口初版', 73),
  (@t1, 1, 37.5, 2.0, '消息通道联调与字段对齐', 73);

SET @t2 = (SELECT task_id FROM rdm_project_task WHERE project_id = 1 AND task_name = '流程引擎性能优化' LIMIT 1);
DELETE FROM rdm_task_progress_log WHERE task_id = @t2;
INSERT INTO rdm_task_progress_log (task_id, project_id, progress, hours, remark, create_by) VALUES
  (@t2, 1, 50.0,  3.0, '审批链查询 SQL 优化', 73),
  (@t2, 1, 100.0, 4.0, '索引调整完成, 压测通过', 73);
