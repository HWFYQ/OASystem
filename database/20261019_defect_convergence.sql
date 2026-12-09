-- =====================================================================
-- 第三件：缺陷收敛曲线 + 自动预警规则（挂在既有 aoa_automation_rule 引擎上）
-- 1) rdm_bug.closed_date  缺陷关闭日期（收敛曲线的“关闭累计”数据源）
-- 2) 演示回填：给已关闭/已验证缺陷补关闭日期；给任务补 requirement_id（让燃尽口径更准）
-- 3) 新增两条触发类型：BUG_OVERDUE（缺陷超期未处理）、ITER_STALLED（迭代停滞）
-- =====================================================================
USE oasys;

-- 1. 关闭日期字段（MySQL 8 幂等加列）
SET @has_closed := (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema='oasys' AND table_name='rdm_bug' AND column_name='closed_date');
SET @sql := IF(@has_closed=0, 'ALTER TABLE rdm_bug ADD COLUMN closed_date DATE DEFAULT NULL COMMENT ''关闭/验证日期''', 'SELECT 1');
PREPARE s1 FROM @sql; EXECUTE s1; DEALLOCATE PREPARE s1;

-- 2. 演示回填
-- 缺陷时间轴铺开到近 28 天（演示库专用，否则收敛曲线只有一天数据，看不出趋势）
UPDATE rdm_bug SET create_time = DATE_SUB(NOW(), INTERVAL (bug_id * 5 % 28) DAY),
                   found_date = DATE(DATE_SUB(NOW(), INTERVAL (bug_id * 5 % 28) DAY))
 WHERE 1 = 1;
UPDATE rdm_bug SET closed_date = DATE_ADD(DATE(create_time), INTERVAL (bug_id % 6 + 1) DAY)
 WHERE closed_date IS NULL AND status IN ('CLOSED', 'VERIFIED');
-- 演示：把部分项目任务挂到同项目的需求上（燃尽图口径 = 需求 + 需求下的任务）
UPDATE rdm_project_task t
  JOIN (SELECT requirement_id, project_id FROM rdm_requirement) r
    ON r.project_id = t.project_id
   SET t.requirement_id = r.requirement_id
 WHERE t.requirement_id IS NULL AND t.task_type = 'TASK';

-- 3. 自动预警规则（enabled=0，管理员在「系统管理 → 自动化规则」启用后生效）
INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT '缺陷超期未处理提醒', 'BUG_OVERDUE',
       JSON_OBJECT('days', 3, 'severity', '', 'cooldownHours', 24, 'limit', 20),
       'NOTIFY', JSON_OBJECT('notify', true, 'title', '缺陷超期未处理'), 0,
       '超过要求解决日期仍未关闭的缺陷，自动通知处理人', 1
WHERE NOT EXISTS (SELECT 1 FROM aoa_automation_rule WHERE trigger_type = 'BUG_OVERDUE');

INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT '迭代连续停滞预警', 'ITER_STALLED',
       JSON_OBJECT('days', 3, 'cooldownHours', 24, 'limit', 10),
       'NOTIFY', JSON_OBJECT('notify', true, 'title', '迭代进度停滞'), 0,
       '迭代连续 N 天剩余工作量无变化，通知项目负责人', 1
WHERE NOT EXISTS (SELECT 1 FROM aoa_automation_rule WHERE trigger_type = 'ITER_STALLED');
