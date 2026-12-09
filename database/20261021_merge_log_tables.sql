-- =====================================================================
-- 合并 4 张日志表 → rdm_biz_log（2026-10-21）
--
--   rdm_project_log             6 行  项目操作日志
--   rdm_requirement_log         7 行  需求操作日志（含字段级变更）
--   rdm_requirement_stage_log  36 行  需求阶段流转日志
--   rdm_task_progress_log       5 行  任务进度填报日志
--                     合计     54 行
--
-- 合并理由：四张表都是"谁在什么时候对什么做了什么"的留痕，
-- 结构高度同构，用 biz_type + log_type 区分即可，无需各建一张。
-- =====================================================================
USE oasys;

-- ---------- 1) 建统一日志表 ----------
CREATE TABLE IF NOT EXISTS rdm_biz_log (
  log_id       BIGINT       NOT NULL AUTO_INCREMENT,
  biz_type     VARCHAR(20)  NOT NULL                COMMENT '业务类型：PROJECT/REQUIREMENT/TASK',
  biz_id       BIGINT       NOT NULL                COMMENT '业务对象ID',
  project_id   BIGINT       NULL                     COMMENT '冗余所属项目，便于按项目查',
  log_type     VARCHAR(20)  NOT NULL                 COMMENT 'OPERATE操作/STAGE阶段流转/PROGRESS进度填报',
  action       VARCHAR(30)  NULL                     COMMENT '操作类型，如 CREATE/UPDATE/REVIEW/STAGE_CHANGE',
  from_status  VARCHAR(20)  NULL                     COMMENT '流转前状态',
  to_status    VARCHAR(20)  NULL                     COMMENT '流转后状态',
  field_name   VARCHAR(50)  NULL                     COMMENT '变更字段名（字段级日志）',
  old_value    VARCHAR(500) NULL,
  new_value    VARCHAR(500) NULL,
  progress     DECIMAL(5,2) NULL                     COMMENT '进度百分比（进度填报日志）',
  hours        DECIMAL(6,1) NULL                     COMMENT '投入工时（进度填报日志）',
  content      VARCHAR(500) NULL                     COMMENT '日志内容',
  operator_id  BIGINT       NULL                     COMMENT '操作人',
  create_time  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (log_id),
  KEY idx_biz_log_biz     (biz_type, biz_id),
  KEY idx_biz_log_project (project_id),
  KEY idx_biz_log_time    (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
  COMMENT='业务操作日志（合并项目日志/需求日志/需求阶段日志/任务进度日志）';

-- ---------- 2) 迁移（旧表存在才迁，保证幂等；迁完即删旧表） ----------
DROP PROCEDURE IF EXISTS tmp_merge_logs;
DELIMITER //
CREATE PROCEDURE tmp_merge_logs()
BEGIN
  -- 项目操作日志
  IF EXISTS (SELECT 1 FROM information_schema.tables
             WHERE table_schema='oasys' AND table_name='rdm_project_log') THEN
    INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action, content, operator_id, create_time)
    SELECT 'PROJECT', project_id, project_id, 'OPERATE', action, detail, create_by, create_time
    FROM rdm_project_log;
  END IF;

  -- 需求操作日志（字段级变更）
  IF EXISTS (SELECT 1 FROM information_schema.tables
             WHERE table_schema='oasys' AND table_name='rdm_requirement_log') THEN
    INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action,
                             field_name, old_value, new_value, content, operator_id, create_time)
    SELECT 'REQUIREMENT', l.requirement_id, r.project_id, 'OPERATE', l.action,
           l.field, l.old_value, l.new_value, l.remark, l.operator_id, l.create_time
    FROM rdm_requirement_log l
    LEFT JOIN rdm_requirement r ON r.requirement_id = l.requirement_id;
  END IF;

  -- 需求阶段流转日志
  IF EXISTS (SELECT 1 FROM information_schema.tables
             WHERE table_schema='oasys' AND table_name='rdm_requirement_stage_log') THEN
    INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action,
                             from_status, to_status, content, operator_id, create_time)
    SELECT 'REQUIREMENT', s.requirement_id, r.project_id, 'STAGE', 'STAGE_CHANGE',
           s.from_status, s.to_status, s.remark, s.operator_id, s.change_time
    FROM rdm_requirement_stage_log s
    LEFT JOIN rdm_requirement r ON r.requirement_id = s.requirement_id;
  END IF;

  -- 任务进度填报日志
  IF EXISTS (SELECT 1 FROM information_schema.tables
             WHERE table_schema='oasys' AND table_name='rdm_task_progress_log') THEN
    INSERT INTO rdm_biz_log (biz_type, biz_id, project_id, log_type, action,
                             progress, hours, content, operator_id, create_time)
    SELECT 'TASK', task_id, project_id, 'PROGRESS', 'PROGRESS',
           progress, hours, remark, create_by, create_time
    FROM rdm_task_progress_log;
  END IF;
END //
DELIMITER ;
CALL tmp_merge_logs();
DROP PROCEDURE IF EXISTS tmp_merge_logs;

-- ---------- 3) 删 4 张旧表 ----------
DROP TABLE IF EXISTS rdm_project_log;
DROP TABLE IF EXISTS rdm_requirement_log;
DROP TABLE IF EXISTS rdm_requirement_stage_log;
DROP TABLE IF EXISTS rdm_task_progress_log;

-- ---------- 4) 校验 ----------
SELECT '--- 合并后按类型分布 ---' AS t;
SELECT biz_type 业务类型, log_type 日志类型, COUNT(*) 条数
FROM rdm_biz_log GROUP BY biz_type, log_type ORDER BY biz_type, log_type;

SELECT '--- 旧表是否残留（期望 0）---' AS t;
SELECT COUNT(*) 残留旧表数 FROM information_schema.tables
WHERE table_schema='oasys'
  AND table_name IN ('rdm_project_log','rdm_requirement_log',
                     'rdm_requirement_stage_log','rdm_task_progress_log');

SELECT '--- rdm 表总数 ---' AS t;
SELECT COUNT(*) rdm表数 FROM information_schema.tables
WHERE table_schema='oasys' AND table_name LIKE 'rdm%';
