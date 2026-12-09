-- ============================================================================
-- 智能表格 P2：自动化 DAG（在既有 aoa_automation_rule 上叠加节点层）
-- 口径：
--   1) 不重建老引擎（oa-cloud-system 的 AutomationRuleService 仍在跑流程/考勤/会议/库存等规则），
--      新规则统一用 SHEET_ 前缀的触发类型，老引擎遇到未知类型返回空、不会报错；
--      同时给老引擎的扫描 SQL 加 NOT LIKE 'SHEET\_%'，避免两边各跑一遍；
--   2) 节点链用 sort 顺序 + goto 跳转表达分支，只允许向后跳（向前跳限 ITERATOR），防死循环；
--   3) 条件里的表达式（expr）走 SheetExpressionValidator 白名单；
--   4) 取值对齐真实数据：缺陷等级是 BLOCKER/MAJOR（不是口头口径的 P0/P1），
--      阶段状态是 NOT_STARTED/BLOCKED/PASSED。
-- 幂等：可重复执行
-- ============================================================================

-- ------------------------------------------------ 1) 自动化节点 / 运行留痕
CREATE TABLE IF NOT EXISTS aoa_automation_node (
  node_id   BIGINT NOT NULL AUTO_INCREMENT,
  rule_id   BIGINT NOT NULL,
  node_type VARCHAR(40)  NOT NULL COMMENT 'CONDITION/UPDATE_ROW/NOTIFY/TODO/HTTP/ITERATOR/LOG',
  node_name VARCHAR(120) NULL,
  config    JSON NULL,
  sort      INT NOT NULL DEFAULT 0,
  enabled   TINYINT NOT NULL DEFAULT 1,
  PRIMARY KEY (node_id), KEY idx_node_rule (rule_id, sort)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='自动化规则节点（DAG）';

CREATE TABLE IF NOT EXISTS aoa_automation_run (
  run_id       BIGINT NOT NULL AUTO_INCREMENT,
  rule_id      BIGINT NOT NULL,
  trigger_type VARCHAR(40),
  status       VARCHAR(20) NOT NULL COMMENT 'SUCCESS/SKIP/FAIL',
  target_count INT NOT NULL DEFAULT 0,
  start_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  end_time     DATETIME NULL,
  cost_ms      INT NULL,
  error_msg    VARCHAR(1000) NULL,
  PRIMARY KEY (run_id), KEY idx_run_rule (rule_id, start_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='自动化运行记录';

CREATE TABLE IF NOT EXISTS aoa_automation_node_run (
  node_run_id BIGINT NOT NULL AUTO_INCREMENT,
  run_id      BIGINT NOT NULL,
  rule_id     BIGINT NOT NULL,
  node_id     BIGINT NULL,
  node_type   VARCHAR(40),
  node_name   VARCHAR(120),
  target_key  VARCHAR(120) NULL COMMENT '命中对象，如 TASK:28；用于同规则同节点去重',
  status      VARCHAR(20) NOT NULL COMMENT 'SUCCESS/SKIP/FAIL',
  input       JSON NULL,
  output      JSON NULL,
  cost_ms     INT NULL,
  error_msg   VARCHAR(1000) NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (node_run_id),
  KEY idx_noderun (run_id),
  KEY idx_noderun_dedupe (rule_id, node_id, target_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='自动化节点运行明细';

-- ------------------------------------------------ 2) 注册缺陷表 / 阶段表（只读，自动化扫描用）
-- adapter_bean 留空：这两张表本期只做自动化扫描与通知，写入需要对应 Adapter，暂不开
INSERT IGNORE INTO sheet_table
  (table_code, table_name, source_type, source_table, adapter_bean, scope_type, config, status, is_deleted)
VALUES
  ('BUG', '研发缺陷', 'MAPPED', 'rdm_bug', '', 'RDM_PROJECT',
   JSON_OBJECT('from', CONCAT('rdm_bug b LEFT JOIN rdm_project p ON p.project_id = b.project_id ',
                              'LEFT JOIN aoa_user ua ON ua.user_id = b.assignee_id'),
               'pk', 'b.bug_id', 'projectFilter', 'b.project_id'),
   'NORMAL', 0),
  ('STAGE', '项目阶段', 'MAPPED', 'rdm_stage', '', 'RDM_PROJECT',
   JSON_OBJECT('from', CONCAT('rdm_stage s LEFT JOIN rdm_project p ON p.project_id = s.project_id ',
                              'LEFT JOIN aoa_user uo ON uo.user_id = s.owner_id'),
               'pk', 's.stage_id', 'projectFilter', 's.project_id'),
   'NORMAL', 0);

-- 缺陷字段
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'bug_code', '缺陷编号', '一、基本信息', 1, 'TEXT', 'b.bug_code', NULL, 1, 1, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'title', '标题', '一、基本信息', 1, 'TEXT', 'b.title', NULL, 2, 0, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'project_name', '所属项目', '一、基本信息', 1, 'TEXT', 'p.project_name', NULL, 3, 0, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'severity', '严重程度', '二、处理', 2, 'SELECT', 'b.severity',
       JSON_OBJECT('options', JSON_ARRAY(
         JSON_OBJECT('value','BLOCKER','label','致命','colorToken','danger'),
         JSON_OBJECT('value','MAJOR','label','严重','colorToken','warning'),
         JSON_OBJECT('value','MINOR','label','一般','colorToken','info'),
         JSON_OBJECT('value','TRIVIAL','label','轻微','colorToken','default'))), 4, 0, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'status', '状态', '二、处理', 2, 'SELECT', 'b.status',
       JSON_OBJECT('options', JSON_ARRAY(
         JSON_OBJECT('value','CLOSED','label','已关闭','colorToken','success'),
         JSON_OBJECT('value','VERIFIED','label','已验证','colorToken','primary'),
         JSON_OBJECT('value','FIXED','label','已修复','colorToken','primary'))), 5, 0, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'assignee_id', '处理人', '二、处理', 2, 'USER', 'b.assignee_id',
       JSON_OBJECT('displayExpr', 'ua.user_realname'), 6, 0, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'due_date', '要求解决日期', '三、时间', 3, 'DATE', 'b.due_date', NULL, 7, 0, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'overdue_days', '超期天数', '三、时间', 3, 'FORMULA',
       CONCAT('(CASE WHEN b.status <> ''CLOSED'' AND b.due_date IS NOT NULL ',
              'AND b.due_date < CURDATE() THEN DATEDIFF(CURDATE(), b.due_date) ELSE 0 END)'),
       JSON_OBJECT('resultType', 'NUMBER'), 8, 0, 0
FROM sheet_table WHERE table_code='BUG';

-- 阶段字段
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'stage_name', '阶段名称', '一、基本信息', 1, 'TEXT', 's.stage_name', NULL, 1, 1, 0
FROM sheet_table WHERE table_code='STAGE';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'stage_code', '阶段编码', '一、基本信息', 1, 'TEXT', 's.stage_code', NULL, 2, 0, 0
FROM sheet_table WHERE table_code='STAGE';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'project_name', '所属项目', '一、基本信息', 1, 'TEXT', 'p.project_name', NULL, 3, 0, 0
FROM sheet_table WHERE table_code='STAGE';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'status', '准出状态', '二、准出', 2, 'SELECT', 's.status',
       JSON_OBJECT('options', JSON_ARRAY(
         JSON_OBJECT('value','NOT_STARTED','label','未开始','colorToken','info'),
         JSON_OBJECT('value','BLOCKED','label','门禁未通过','colorToken','danger'),
         JSON_OBJECT('value','PASSED','label','准出通过','colorToken','success'))), 4, 0, 0
FROM sheet_table WHERE table_code='STAGE';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'progress', '进度', '二、准出', 2, 'PROGRESS', 's.progress', NULL, 5, 0, 0
FROM sheet_table WHERE table_code='STAGE';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'owner_id', '负责人', '三、责任人', 3, 'USER', 's.owner_id',
       JSON_OBJECT('displayExpr', 'uo.user_realname'), 6, 0, 0
FROM sheet_table WHERE table_code='STAGE';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'plan_start', '计划开始', '四、计划', 4, 'DATE', 's.plan_start', NULL, 7, 0, 0
FROM sheet_table WHERE table_code='STAGE';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'plan_end', '计划完成', '四、计划', 4, 'DATE', 's.plan_end', NULL, 8, 0, 0
FROM sheet_table WHERE table_code='STAGE';

-- ------------------------------------------------ 3) 6 条规则
INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT * FROM (
  SELECT '任务逾期催办（≥2天升级）' AS rule_name,
         'SHEET_SCAN' AS trigger_type,
         JSON_OBJECT('table','TASK','cron','0 0 9 * * *','limit',50,
                     'filters', JSON_ARRAY(JSON_OBJECT('field','status','operator','ne','value','DONE'))) AS trigger_config,
         'DAG' AS action_type,
         JSON_OBJECT('engine','sheet-dag') AS action_config,
         1 AS enabled,
         '逾期1天催办负责人；逾期≥2天抄送项目经理并生成待办' AS remark,
         1 AS create_by
) x WHERE NOT EXISTS (SELECT 1 FROM (SELECT rule_name FROM aoa_automation_rule) y
                      WHERE y.rule_name = x.rule_name);

INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT * FROM (
  SELECT '子任务全部完成→父任务自动完成' AS rule_name,
         'SHEET_FIELD_CHANGE' AS trigger_type,
         JSON_OBJECT('table','TASK','field','status','to', JSON_ARRAY('DONE')) AS trigger_config,
         'DAG' AS action_type, JSON_OBJECT('engine','sheet-dag') AS action_config,
         1 AS enabled, '子任务置 DONE 时检查父任务，全部子任务完成后父任务自动置 DONE（父进度=子平均）' AS remark,
         1 AS create_by
) x WHERE NOT EXISTS (SELECT 1 FROM (SELECT rule_name FROM aoa_automation_rule) y
                      WHERE y.rule_name = x.rule_name);

INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT * FROM (
  SELECT '阶段准出通过→生成下一阶段任务包' AS rule_name,
         'SHEET_SCAN' AS trigger_type,
         JSON_OBJECT('table','STAGE','cron','0 0 10 * * *','limit',20,
                     'filters', JSON_ARRAY(JSON_OBJECT('field','status','operator','eq','value','PASSED'))) AS trigger_config,
         'DAG' AS action_type, JSON_OBJECT('engine','sheet-dag') AS action_config,
         1 AS enabled,
         '阶段准出通过(PASSED)后给负责人生成任务包待办；真正的批量建任务需要 CREATE_ROW 节点（NATIVE 记录，P4）' AS remark,
         1 AS create_by
) x WHERE NOT EXISTS (SELECT 1 FROM (SELECT rule_name FROM aoa_automation_rule) y
                      WHERE y.rule_name = x.rule_name);

INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT * FROM (
  SELECT '任务逾期≥3天每日预警' AS rule_name,
         'SHEET_SCAN' AS trigger_type,
         JSON_OBJECT('table','TASK','cron','0 0 18 * * *','limit',50,
                     'filters', JSON_ARRAY(JSON_OBJECT('field','status','operator','ne','value','DONE'))) AS trigger_config,
         'DAG' AS action_type, JSON_OBJECT('engine','sheet-dag') AS action_config,
         1 AS enabled, '每天18点扫描逾期≥3天的任务，提醒负责人并抄送项目经理' AS remark,
         1 AS create_by
) x WHERE NOT EXISTS (SELECT 1 FROM (SELECT rule_name FROM aoa_automation_rule) y
                      WHERE y.rule_name = x.rule_name);

INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT * FROM (
  SELECT '高等级缺陷超期未闭环催办' AS rule_name,
         'SHEET_SCAN' AS trigger_type,
         JSON_OBJECT('table','BUG','cron','0 30 9 * * *','limit',50,
                     'filters', JSON_ARRAY(JSON_OBJECT('field','status','operator','ne','value','CLOSED'))) AS trigger_config,
         'DAG' AS action_type, JSON_OBJECT('engine','sheet-dag') AS action_config,
         1 AS enabled,
         '致命/严重(BLOCKER/MAJOR)缺陷超过要求解决日期仍未闭环，催办处理人（口径对齐库内真实等级取值）' AS remark,
         1 AS create_by
) x WHERE NOT EXISTS (SELECT 1 FROM (SELECT rule_name FROM aoa_automation_rule) y
                      WHERE y.rule_name = x.rule_name);

INSERT INTO aoa_automation_rule
  (rule_name, trigger_type, trigger_config, action_type, action_config, enabled, remark, create_by)
SELECT * FROM (
  SELECT '每周一计划体检（周报草稿）' AS rule_name,
         'SHEET_SCAN' AS trigger_type,
         JSON_OBJECT('table','TASK','cron','0 0 9 * * 1','limit',100) AS trigger_config,
         'DAG' AS action_type, JSON_OBJECT('engine','sheet-dag') AS action_config,
         0 AS enabled, 'P3a 规则版体检上线后再启用（先留配置，默认关闭不打扰）' AS remark,
         1 AS create_by
) x WHERE NOT EXISTS (SELECT 1 FROM (SELECT rule_name FROM aoa_automation_rule) y
                      WHERE y.rule_name = x.rule_name);

-- ------------------------------------------------ 4) 规则节点
-- 规则 1：任务逾期催办（≥2 天升级）
INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'CONDITION', '是否逾期',
       JSON_OBJECT('branches', JSON_ARRAY(
         JSON_OBJECT('when', JSON_OBJECT('field','overdue_days','operator','gte','value',1), 'goto', 20)),
         'else', JSON_OBJECT('goto', 999)), 10
FROM aoa_automation_rule r
WHERE r.rule_name = '任务逾期催办（≥2天升级）'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 10);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'NOTIFY', '催办负责人',
       JSON_OBJECT('title','任务逾期催办','to','owner_id',
                   'content','任务《${task_name}》已逾期 ${overdue_days} 天（计划完成 ${plan_end}），请尽快处理'), 20
FROM aoa_automation_rule r
WHERE r.rule_name = '任务逾期催办（≥2天升级）'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 20);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'CONDITION', '逾期是否≥2天',
       JSON_OBJECT('branches', JSON_ARRAY(
         JSON_OBJECT('when', JSON_OBJECT('field','overdue_days','operator','gte','value',2), 'goto', 40)),
         'else', JSON_OBJECT('goto', 999)), 30
FROM aoa_automation_rule r
WHERE r.rule_name = '任务逾期催办（≥2天升级）'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 30);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'NOTIFY', '抄送项目经理',
       JSON_OBJECT('title','任务逾期升级','to','project_manager',
                   'content','任务《${task_name}》逾期 ${overdue_days} 天仍未完成，已同步项目负责人'), 40
FROM aoa_automation_rule r
WHERE r.rule_name = '任务逾期催办（≥2天升级）'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 40);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'TODO', '生成跟进待办',
       JSON_OBJECT('title','跟进逾期任务：${task_name}','to','owner_id','dueInDays',1), 50
FROM aoa_automation_rule r
WHERE r.rule_name = '任务逾期催办（≥2天升级）'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 50);

-- 规则 2：子任务全部完成 → 父任务自动完成
INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'CONDITION', '是否子任务',
       JSON_OBJECT('branches', JSON_ARRAY(
         JSON_OBJECT('when', JSON_OBJECT('field','parent_id','operator','notnull'), 'goto', 20)),
         'else', JSON_OBJECT('goto', 999)), 10
FROM aoa_automation_rule r
WHERE r.rule_name = '子任务全部完成→父任务自动完成'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 10);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'CONDITION', '兄弟任务是否全完成',
       JSON_OBJECT('expr', JSON_OBJECT(
         'sql', '(SELECT COUNT(*) FROM rdm_project_task c WHERE c.parent_id = t.parent_id AND c.status <> ''DONE'') = 0',
         'goto', 30),
         'else', JSON_OBJECT('goto', 999)), 20
FROM aoa_automation_rule r
WHERE r.rule_name = '子任务全部完成→父任务自动完成'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 20);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'UPDATE_ROW', '父任务置完成',
       JSON_OBJECT('table','TASK','target','parent_id','field','status','value','DONE'), 30
FROM aoa_automation_rule r
WHERE r.rule_name = '子任务全部完成→父任务自动完成'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 30);

-- 规则 3：阶段准出通过 → 生成下一阶段任务包（本期落到待办）
INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'TODO', '生成任务包待办',
       JSON_OBJECT('title','为阶段《${stage_name}》生成下一阶段任务包','to','owner_id','dueInDays',3), 10
FROM aoa_automation_rule r
WHERE r.rule_name = '阶段准出通过→生成下一阶段任务包'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 10);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'NOTIFY', '通知负责人',
       JSON_OBJECT('title','阶段《${stage_name}》已准出通过','to','owner_id',
                   'content','准出通过，请准备下一阶段任务包（计划开始 ${plan_start}）'), 20
FROM aoa_automation_rule r
WHERE r.rule_name = '阶段准出通过→生成下一阶段任务包'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 20);

-- 规则 4：逾期≥3天每日预警
INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'CONDITION', '逾期是否≥3天',
       JSON_OBJECT('branches', JSON_ARRAY(
         JSON_OBJECT('when', JSON_OBJECT('field','overdue_days','operator','gte','value',3), 'goto', 20)),
         'else', JSON_OBJECT('goto', 999)), 10
FROM aoa_automation_rule r
WHERE r.rule_name = '任务逾期≥3天每日预警'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 10);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'NOTIFY', '预警负责人与项目经理',
       JSON_OBJECT('title','任务逾期预警','to','owner_id','cc','project_manager',
                   'content','任务《${task_name}》逾期 ${overdue_days} 天，请评估是否需要调整计划'), 20
FROM aoa_automation_rule r
WHERE r.rule_name = '任务逾期≥3天每日预警'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 20);

-- 规则 5：高等级缺陷超期未闭环
INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'CONDITION', '是否高等级',
       JSON_OBJECT('branches', JSON_ARRAY(
         JSON_OBJECT('when', JSON_OBJECT('field','severity','operator','in','value', JSON_ARRAY('BLOCKER','MAJOR')), 'goto', 20)),
         'else', JSON_OBJECT('goto', 999)), 10
FROM aoa_automation_rule r
WHERE r.rule_name = '高等级缺陷超期未闭环催办'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 10);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'CONDITION', '是否已超期',
       JSON_OBJECT('branches', JSON_ARRAY(
         JSON_OBJECT('when', JSON_OBJECT('field','overdue_days','operator','gte','value',1), 'goto', 30)),
         'else', JSON_OBJECT('goto', 999)), 20
FROM aoa_automation_rule r
WHERE r.rule_name = '高等级缺陷超期未闭环催办'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 20);

INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'NOTIFY', '催办处理人',
       JSON_OBJECT('title','高等级缺陷超期未闭环','to','assignee_id',
                   'content','缺陷【${bug_code}】《${title}》已超期 ${overdue_days} 天未闭环，请尽快处理'), 30
FROM aoa_automation_rule r
WHERE r.rule_name = '高等级缺陷超期未闭环催办'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 30);

-- ------------------------------------------------ 5) 自动化用的隐藏字段：project_id
-- "抄送项目经理"要按项目找 manager_user_id；project_id 只给自动化用，视图里隐藏
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'project_id', '项目ID', '一、基本信息', 1, 'NUMBER', 't.project_id', NULL, 46, 0, 0
FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'project_id', '项目ID', '一、基本信息', 1, 'NUMBER', 'b.project_id', NULL, 9, 0, 0
FROM sheet_table WHERE table_code='BUG';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'project_id', '项目ID', '一、基本信息', 1, 'NUMBER', 's.project_id', NULL, 9, 0, 0
FROM sheet_table WHERE table_code='STAGE';

-- 视图列白名单按"全字段可见 + 显式隐藏"自动重建，新增字段不会再被白名单挡住
UPDATE sheet_view v JOIN sheet_table t ON t.table_id = v.table_id
SET v.config = JSON_SET(v.config, '$.columns',
      (SELECT JSON_ARRAYAGG(JSON_OBJECT('key', x.field_key, 'visible', x.vis))
       FROM (SELECT f.field_key AS field_key,
                    CASE WHEN f.field_key IN ('parent_id', 'project_id') THEN 0 ELSE 1 END AS vis
             FROM sheet_field f WHERE f.table_id = t.table_id AND f.is_deleted = 0
             ORDER BY f.sort) x))
WHERE t.table_code = 'TASK' AND v.view_type = 'GRID';

-- 每日预警允许重复执行（催办类去重，预警类不去重）
UPDATE aoa_automation_node n
SET n.config = JSON_SET(n.config, '$.repeat', 1)
WHERE n.rule_id = (SELECT rule_id FROM (SELECT rule_id FROM aoa_automation_rule
                   WHERE rule_name = '任务逾期≥3天每日预警') y)
  AND n.sort = 20;

-- ------------------------------------------------ 6) 菜单：自动化运行日志（挂在研发项目管理 73 下）
INSERT INTO `aoa_sys_menu` (`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT '自动化运行日志', 'Setting', '/sheet/automation', 73, 14, 2, 'C', 1, 'sheet:rule:manage'
WHERE NOT EXISTS (SELECT 1 FROM (SELECT menu_id FROM `aoa_sys_menu` WHERE menu_url = '/sheet/automation') x);

-- 规则 6：每周一计划体检（默认关闭）
INSERT INTO aoa_automation_node (rule_id, node_type, node_name, config, sort)
SELECT r.rule_id, 'TODO', '生成周报草稿',
       JSON_OBJECT('title','生成本周计划体检周报草稿','to','project_manager','dueInDays',1), 10
FROM aoa_automation_rule r
WHERE r.rule_name = '每周一计划体检（周报草稿）'
  AND NOT EXISTS (SELECT 1 FROM (SELECT rule_id, sort FROM aoa_automation_node) n
                  WHERE n.rule_id = r.rule_id AND n.sort = 10);
