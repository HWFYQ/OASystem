-- ============================================================================
-- 逾期台账：项目层逾期 + 历史月份回填
--
-- 两个问题：
--   1. 三个项目的基线承诺都在未来，项目层逾期恒为 0，「项目逾期」页签是空的。
--      但项目层是「对外的承诺」——基线承诺到期没交付就是逾期，
--      后来把当前计划改到 2027 年，不该把逾期洗掉。这正是「按基线判」的意义，
--      所以这里把项目 1、3 的基线承诺设为过去日期，当前计划保持不动，
--      项目卡片上就能看到「基线承诺 / 当前计划」的差异。
--   2. 近 6 个月的新增逾期只有后三个月有数，前三个月的趋势是空的。
--      回填三条历史遗留任务，让月度趋势有参照。
--
-- 幂等：基线用 UPDATE；任务按 task_name 判重后再插，重复执行不会叠加。
-- ============================================================================

USE oasys;

/* --- 1. 基线承诺回到过去：改过计划也洗不掉逾期 --- */
UPDATE rdm_baseline
SET plan_end_date = DATE_SUB(CURDATE(), INTERVAL 78 DAY)
WHERE project_id = 1 AND status = 'ACTIVE';

UPDATE rdm_baseline
SET plan_end_date = DATE_SUB(CURDATE(), INTERVAL 40 DAY)
WHERE project_id = 3 AND status = 'ACTIVE';

/* --- 2. 历史遗留任务：撑起月度趋势的前三个月 --- */
INSERT INTO rdm_project_task
  (project_id, task_name, task_type, status, progress, owner_id, assigner_id,
   plan_start, plan_end, create_by, description)
SELECT 1, '权限模型灰度验证', 'TASK', 'IN_PROGRESS', 60.00, 73, 66,
       '2026-06-01', '2026-07-16', 66, '历史遗留：灰度范围一直没敲定，拖到现在'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.task_name = '权限模型灰度验证');

INSERT INTO rdm_project_task
  (project_id, task_name, task_type, status, progress, owner_id, assigner_id,
   plan_start, plan_end, create_by, description)
SELECT 2, '消息推送压测', 'TASK', 'IN_PROGRESS', 45.00, 74, 67,
       '2026-07-01', '2026-08-12', 67, '历史遗留：压测环境优先级被挤压'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.task_name = '消息推送压测');

INSERT INTO rdm_project_task
  (project_id, task_name, task_type, status, progress, owner_id, assigner_id,
   plan_start, plan_end, create_by, description)
SELECT 3, '知识库导入工具', 'TASK', 'IN_PROGRESS', 55.00, 75, 66,
       '2026-08-10', '2026-09-08', 66, '历史遗留：等文档解析服务升级'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.task_name = '知识库导入工具');

/* 历史遗留也认了根因：老账更要说清楚为什么挂着 */
UPDATE rdm_project_task
SET root_cause = 'PLAN', root_cause_note = '灰度范围迟迟未敲定，属于排期问题',
    root_cause_by = 66, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 40 DAY)
WHERE task_name = '权限模型灰度验证' AND root_cause IS NULL;

UPDATE rdm_project_task
SET root_cause = 'RESOURCE', root_cause_note = '压测环境被临时征用',
    root_cause_by = 67, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 40 DAY)
WHERE task_name = '消息推送压测' AND root_cause IS NULL;

UPDATE rdm_project_task
SET root_cause = 'DEPENDENCY', root_cause_note = '依赖文档解析服务升级版本',
    root_cause_by = 66, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 40 DAY)
WHERE task_name = '知识库导入工具' AND root_cause IS NULL;

SELECT '项目层逾期与历史月份补充完成' AS result,
       (SELECT COUNT(*) FROM rdm_project p
          LEFT JOIN rdm_baseline b ON b.project_id = p.project_id AND b.status = 'ACTIVE'
         WHERE COALESCE(b.plan_end_date, p.plan_end_date) < CURDATE()
           AND p.status NOT IN ('DONE','CLOSED','ARCHIVED','SETTLING','LOST')) AS overdue_projects,
       (SELECT COUNT(*) FROM rdm_project_task WHERE plan_end < CURDATE()
          AND status NOT IN ('DONE','SUSPENDED')) AS overdue_tasks;
