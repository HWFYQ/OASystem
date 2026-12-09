-- ============================================================================
-- 智能表格 P1：关联表 + LOOKUP / ROLLUP / FORMULA 字段 + 视图列白名单刷新
-- 口径：能力基线 = 飞书免费版 ∪ 钉钉免费版，预算 0
-- 约定：
--   1) 本期 LOOKUP / ROLLUP / FORMULA 都是「受控 SQL 表达式」：写入元数据前过白名单校验
--      （SheetExpressionValidator），校验通过后才能用于 SELECT / WHERE / ORDER BY；
--   2) sheet_link 先建表，可编辑的 LINK 字段（写 sheet_link）在 P1 后半段接入，
--      本期跨表引用走外键表达式，读路径完全一致；
--   3) 公式不做"前端算"，也不做全 Excel 兼容，只支持白名单函数。
-- 幂等：可重复执行
-- ============================================================================

-- ------------------------------------------------ 1) 跨表关联（LINK 字段）
CREATE TABLE IF NOT EXISTS sheet_link (
  link_id    BIGINT NOT NULL AUTO_INCREMENT,
  field_id   BIGINT NOT NULL,
  source_key VARCHAR(64) NOT NULL COMMENT '源记录业务主键（字符串，兼容各表）',
  target_key VARCHAR(64) NOT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (link_id),
  UNIQUE KEY uk_link (field_id, source_key, target_key),
  KEY idx_link_src (field_id, source_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能表格-关联字段链接';

-- ------------------------------------------------ 2) 新增字段
-- LOOKUP：沿 requirement_id 取需求标题（跨表引用）
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'req_title', '关联需求', '五、关联与统计', 5, 'LOOKUP',
       '(SELECT r.title FROM rdm_requirement r WHERE r.requirement_id = t.requirement_id)',
       NULL, 40, 0, 0 FROM sheet_table WHERE table_code='TASK';

-- ROLLUP：子任务数量（同表自关联汇总）
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'child_count', '子任务数', '五、关联与统计', 5, 'ROLLUP',
       '(SELECT COUNT(*) FROM rdm_project_task c WHERE c.parent_id = t.task_id)',
       NULL, 41, 0, 0 FROM sheet_table WHERE table_code='TASK';

-- ROLLUP：子任务平均进度（父任务进度口径：子任务平均）
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'child_avg_progress', '子任务平均进度', '五、关联与统计', 5, 'ROLLUP',
       '(SELECT IFNULL(AVG(c.progress), 0) FROM rdm_project_task c WHERE c.parent_id = t.task_id)',
       NULL, 42, 0, 0 FROM sheet_table WHERE table_code='TASK';

-- ROLLUP：同需求下的缺陷数
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'bug_count', '关联缺陷数', '五、关联与统计', 5, 'ROLLUP',
       '(SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = t.requirement_id)',
       NULL, 43, 0, 0 FROM sheet_table WHERE table_code='TASK';

-- FORMULA：逾期天数（未完成且已过计划完成日）
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'overdue_days', '逾期天数', '五、关联与统计', 5, 'FORMULA',
       CONCAT('(CASE WHEN t.status <> ''DONE'' AND t.plan_end IS NOT NULL AND t.plan_end < CURDATE() ',
              'THEN DATEDIFF(CURDATE(), t.plan_end) ELSE 0 END)'),
       JSON_OBJECT('resultType', 'NUMBER', 'template', 'overdue_days'), 44, 0, 0
FROM sheet_table WHERE table_code='TASK';

-- FORMULA：距计划完成还剩几天（负数=已超期）
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'remaining_days', '剩余天数', '五、关联与统计', 5, 'FORMULA',
       '(CASE WHEN t.plan_end IS NULL THEN NULL ELSE DATEDIFF(t.plan_end, CURDATE()) END)',
       JSON_OBJECT('resultType', 'NUMBER', 'template', 'remaining_days'), 45, 0, 0
FROM sheet_table WHERE table_code='TASK';

-- 公式字段用 UPDATE 兜底：表达式会随口径调整，重跑脚本即自愈（注意 MySQL 里 || 是逻辑或，
-- 拼接字符串必须用 CONCAT，否则表达式会被存成 0）
UPDATE sheet_field f JOIN sheet_table t ON t.table_id = f.table_id
SET f.source_column = CONCAT('(CASE WHEN t.status <> ''DONE'' AND t.plan_end IS NOT NULL ',
                             'AND t.plan_end < CURDATE() THEN DATEDIFF(CURDATE(), t.plan_end) ELSE 0 END)'),
    f.config = JSON_OBJECT('resultType', 'NUMBER', 'template', 'overdue_days')
WHERE t.table_code = 'TASK' AND f.field_key = 'overdue_days';

UPDATE sheet_field f JOIN sheet_table t ON t.table_id = f.table_id
SET f.source_column = '(CASE WHEN t.plan_end IS NULL THEN NULL ELSE DATEDIFF(t.plan_end, CURDATE()) END)',
    f.config = JSON_OBJECT('resultType', 'NUMBER', 'template', 'remaining_days')
WHERE t.table_code = 'TASK' AND f.field_key = 'remaining_days';

UPDATE sheet_field f JOIN sheet_table t ON t.table_id = f.table_id
SET f.source_column = '(SELECT r.title FROM rdm_requirement r WHERE r.requirement_id = t.requirement_id)'
WHERE t.table_code = 'TASK' AND f.field_key = 'req_title';

UPDATE sheet_field f JOIN sheet_table t ON t.table_id = f.table_id
SET f.source_column = '(SELECT COUNT(*) FROM rdm_project_task c WHERE c.parent_id = t.task_id)'
WHERE t.table_code = 'TASK' AND f.field_key = 'child_count';

UPDATE sheet_field f JOIN sheet_table t ON t.table_id = f.table_id
SET f.source_column = '(SELECT IFNULL(AVG(c.progress), 0) FROM rdm_project_task c WHERE c.parent_id = t.task_id)'
WHERE t.table_code = 'TASK' AND f.field_key = 'child_avg_progress';

UPDATE sheet_field f JOIN sheet_table t ON t.table_id = f.table_id
SET f.source_column = '(SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = t.requirement_id)'
WHERE t.table_code = 'TASK' AND f.field_key = 'bug_count';

-- ------------------------------------------------ 3) 刷新表格视图的列白名单（含新字段，父任务列隐藏）
UPDATE sheet_view v JOIN sheet_table t ON t.table_id = v.table_id
SET v.config = JSON_SET(v.config, '$.columns', JSON_ARRAY(
      JSON_OBJECT('key','task_name','visible',1),
      JSON_OBJECT('key','task_type','visible',1),
      JSON_OBJECT('key','project_name','visible',1),
      JSON_OBJECT('key','parent_id','visible',0),
      JSON_OBJECT('key','status','visible',1),
      JSON_OBJECT('key','progress','visible',1),
      JSON_OBJECT('key','plan_start','visible',1),
      JSON_OBJECT('key','plan_end','visible',1),
      JSON_OBJECT('key','is_overdue','visible',1),
      JSON_OBJECT('key','overdue_days','visible',1),
      JSON_OBJECT('key','remaining_days','visible',1),
      JSON_OBJECT('key','owner_id','visible',1),
      JSON_OBJECT('key','assigner_id','visible',1),
      JSON_OBJECT('key','estimated_hours','visible',1),
      JSON_OBJECT('key','consumed_hours','visible',1),
      JSON_OBJECT('key','req_title','visible',1),
      JSON_OBJECT('key','child_count','visible',1),
      JSON_OBJECT('key','child_avg_progress','visible',1),
      JSON_OBJECT('key','bug_count','visible',1)))
WHERE t.table_code = 'TASK' AND v.view_type = 'GRID';

-- 看板/甘特视图补上逾期天数，便于卡片与时间条判断
UPDATE sheet_view v JOIN sheet_table t ON t.table_id = v.table_id
SET v.config = JSON_SET(v.config, '$.columns',
      JSON_ARRAY('task_name','status','owner_id','plan_end','progress','overdue_days'))
WHERE t.table_code = 'TASK' AND v.view_type = 'KANBAN';
