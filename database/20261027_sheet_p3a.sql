-- ============================================================================
-- 智能表格 P3a：规则版计划体检 + WBS 模板库 + 公式模板库
-- 口径：
--   1) 体检不重算业务逻辑：阶段状态沿用 rdm 已推导的 status（BLOCKED=门禁未过），
--      门禁判定只在 RdmStageService 里，表格只读结果；
--   2) 体检结论落库留痕（报告 + 问题清单），可回看历史、可对比；
--   3) WBS 模板只描述"任务包长什么样"，真正的建单走 rdm 的 addTask，
--      业务校验仍然只有一份；
--   4) 公式模板是"口径的固化"：模板里的表达式与 sheet_field 同源，都过白名单校验。
-- 幂等：可重复执行
-- ============================================================================

-- ------------------------------------------------ 1) 公式模板库
CREATE TABLE IF NOT EXISTS sheet_formula_template (
  template_id  BIGINT NOT NULL AUTO_INCREMENT,
  field_key    VARCHAR(64)  NOT NULL COMMENT '与 sheet_field.field_key 对齐',
  field_name   VARCHAR(120) NOT NULL,
  category     VARCHAR(40)  NOT NULL COMMENT 'DATE/NUMBER/LOOKUP/ROLLUP',
  result_type  VARCHAR(20)  NOT NULL COMMENT 'NUMBER/TEXT',
  expression   VARCHAR(1000) NOT NULL,
  params       JSON NULL COMMENT '可调参数，如阈值天数',
  description  VARCHAR(500) NULL,
  sort         INT NOT NULL DEFAULT 0,
  enabled      TINYINT NOT NULL DEFAULT 1,
  PRIMARY KEY (template_id), UNIQUE KEY uk_formula_key (field_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='公式模板库';

INSERT IGNORE INTO sheet_formula_template
  (field_key, field_name, category, result_type, expression, params, description, sort)
VALUES
  ('overdue_days', '逾期天数', 'DATE', 'NUMBER',
   '(CASE WHEN t.status <> ''DONE'' AND t.plan_end IS NOT NULL AND t.plan_end < CURDATE() THEN DATEDIFF(CURDATE(), t.plan_end) ELSE 0 END)',
   NULL, '未完成且已过计划完成日的天数；已完成的不再计逾期', 10),
  ('remaining_days', '剩余天数', 'DATE', 'NUMBER',
   '(CASE WHEN t.plan_end IS NULL THEN NULL ELSE DATEDIFF(t.plan_end, CURDATE()) END)',
   NULL, '距计划完成还有几天，负数表示已超期', 20),
  ('plan_duration', '计划工期', 'DATE', 'NUMBER',
   '(CASE WHEN t.plan_start IS NULL OR t.plan_end IS NULL THEN NULL ELSE DATEDIFF(t.plan_end, t.plan_start) + 1 END)',
   NULL, '计划开始到计划完成的自然日', 30),
  ('is_overdue', '是否逾期', 'DATE', 'NUMBER',
   '(CASE WHEN t.status <> ''DONE'' AND t.plan_end IS NOT NULL AND t.plan_end < CURDATE() THEN 1 ELSE 0 END)',
   NULL, '用于行填色与筛选：1=逾期', 40),
  ('child_count', '子任务数', 'ROLLUP', 'NUMBER',
   '(SELECT COUNT(*) FROM rdm_project_task c WHERE c.parent_id = t.task_id)', NULL,
   '直接子任务数量', 50),
  ('child_avg_progress', '子任务平均进度', 'ROLLUP', 'NUMBER',
   '(SELECT IFNULL(AVG(c.progress), 0) FROM rdm_project_task c WHERE c.parent_id = t.task_id)', NULL,
   '父任务进度的既有口径：子任务平均', 60),
  ('req_title', '关联需求', 'LOOKUP', 'TEXT',
   '(SELECT r.title FROM rdm_requirement r WHERE r.requirement_id = t.requirement_id)', NULL,
   '沿 requirement_id 取需求标题', 70),
  ('bug_count', '关联缺陷数', 'ROLLUP', 'NUMBER',
   '(SELECT COUNT(*) FROM rdm_bug b WHERE b.requirement_id = t.requirement_id)', NULL,
   '同一需求下的缺陷数', 80),
  ('workload_variance', '工时偏差', 'NUMBER', 'NUMBER',
   '(CASE WHEN t.estimated_hours IS NULL OR t.consumed_hours IS NULL THEN NULL ELSE t.consumed_hours - t.estimated_hours END)',
   NULL, '已投入 - 预估，正数表示超支', 90),
  ('progress_gap', '进度缺口', 'NUMBER', 'NUMBER',
   '(CASE WHEN t.plan_start IS NULL OR t.plan_end IS NULL OR t.plan_end = t.plan_start OR t.progress IS NULL THEN NULL WHEN t.status = ''DONE'' THEN 0 ELSE CASE WHEN ROUND(t.progress - 100.0 * DATEDIFF(CURDATE(), t.plan_start) / DATEDIFF(t.plan_end, t.plan_start), 1) < -100 THEN -100 WHEN ROUND(t.progress - 100.0 * DATEDIFF(CURDATE(), t.plan_start) / DATEDIFF(t.plan_end, t.plan_start), 1) > 100 THEN 100 ELSE ROUND(t.progress - 100.0 * DATEDIFF(CURDATE(), t.plan_start) / DATEDIFF(t.plan_end, t.plan_start), 1) END END)',
   NULL, '任务完成进度减时间进度（夹在 -100~100，避免跨月小任务出现极端值）；负数表示落后于计划', 100);

-- 表达式会随口径调整，用 UPDATE 兜底（重跑脚本即自愈）
UPDATE sheet_formula_template
SET expression = '(CASE WHEN t.plan_start IS NULL OR t.plan_end IS NULL OR t.plan_end = t.plan_start OR t.progress IS NULL THEN NULL WHEN t.status = ''DONE'' THEN 0 ELSE CASE WHEN ROUND(t.progress - 100.0 * DATEDIFF(CURDATE(), t.plan_start) / DATEDIFF(t.plan_end, t.plan_start), 1) < -100 THEN -100 WHEN ROUND(t.progress - 100.0 * DATEDIFF(CURDATE(), t.plan_start) / DATEDIFF(t.plan_end, t.plan_start), 1) > 100 THEN 100 ELSE ROUND(t.progress - 100.0 * DATEDIFF(CURDATE(), t.plan_start) / DATEDIFF(t.plan_end, t.plan_start), 1) END END)'
WHERE field_key = 'progress_gap';

-- ------------------------------------------------ 2) WBS 模板库
CREATE TABLE IF NOT EXISTS sheet_wbs_template (
  template_id   BIGINT NOT NULL AUTO_INCREMENT,
  template_code VARCHAR(40) NOT NULL,
  template_name VARCHAR(120) NOT NULL,
  scene         VARCHAR(120) NULL COMMENT '适用场景',
  description   VARCHAR(500) NULL,
  is_system     TINYINT NOT NULL DEFAULT 1,
  is_deleted    TINYINT NOT NULL DEFAULT 0,
  create_by     BIGINT NULL,
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (template_id), UNIQUE KEY uk_wbs_code (template_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='WBS 模板库';

CREATE TABLE IF NOT EXISTS sheet_wbs_template_item (
  item_id      BIGINT NOT NULL AUTO_INCREMENT,
  template_id  BIGINT NOT NULL,
  item_code    VARCHAR(40) NOT NULL,
  item_name    VARCHAR(200) NOT NULL,
  stage_code   VARCHAR(32) NULL COMMENT '归属 SDLC 阶段',
  task_type    VARCHAR(20) NOT NULL DEFAULT 'TASK' COMMENT 'STAGE/MILESTONE/TASK',
  parent_code  VARCHAR(40) NULL COMMENT '父项（同一模板内），为空则挂在根',
  duration_days INT NOT NULL DEFAULT 3 COMMENT '工期（自然日），用于推算计划起止',
  role_key     VARCHAR(40) NULL COMMENT '建议角色：PM/DEV/TEST/OPS/ARCH',
  sort         INT NOT NULL DEFAULT 0,
  description  VARCHAR(500) NULL,
  PRIMARY KEY (item_id), UNIQUE KEY uk_wbs_item (template_id, item_code), KEY idx_wbs_tpl (template_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='WBS 模板明细';

-- 模板 1：标准研发项目（SDLC 七阶段）
INSERT IGNORE INTO sheet_wbs_template (template_code, template_name, scene, description, is_system)
VALUES ('WBS_SDLC_STD', '标准研发项目 WBS（七阶段）', '自研产品/平台类项目，走完整 SDLC',
        '每个阶段一个里程碑父任务，下面挂该阶段的典型任务；工期为经验值，应用时按顺序顺延', 1);

INSERT IGNORE INTO sheet_wbs_template_item
  (template_id, item_code, item_name, stage_code, task_type, parent_code, duration_days, role_key, sort, description)
SELECT tp.template_id, x.item_code, x.item_name, x.stage_code, x.task_type, x.parent_code,
       x.duration_days, x.role_key, x.sort, x.description
FROM sheet_wbs_template tp
JOIN (
  SELECT 'PLAN' AS item_code, '计划与立项' AS item_name, 'PLAN' AS stage_code, 'STAGE' AS task_type,
         CAST(NULL AS CHAR) AS parent_code, 5 AS duration_days, 'PM' AS role_key, 10 AS sort,
         '阶段里程碑：计划与立项' AS description
  UNION ALL SELECT 'PLAN_1', '立项申请与审批', 'PLAN', 'TASK', 'PLAN', 3, 'PM', 11, '提交立项材料并完成审批'
  UNION ALL SELECT 'PLAN_2', '项目计划编制', 'PLAN', 'TASK', 'PLAN', 5, 'PM', 12, '范围/进度/资源/风险计划'
  UNION ALL SELECT 'PLAN_3', '计划评审', 'PLAN', 'MILESTONE', 'PLAN', 1, 'PM', 13, '计划评审通过才进需求阶段'
  UNION ALL SELECT 'REQUIREMENT', '需求分析', 'REQUIREMENT', 'STAGE', NULL, 10, 'PM', 20, '阶段里程碑：需求分析'
  UNION ALL SELECT 'REQ_1', '需求调研', 'REQUIREMENT', 'TASK', 'REQUIREMENT', 5, 'PM', 21, '用户访谈与现状梳理'
  UNION ALL SELECT 'REQ_2', '需求规格说明书', 'REQUIREMENT', 'TASK', 'REQUIREMENT', 5, 'PM', 22, '产出需求规格'
  UNION ALL SELECT 'REQ_3', '需求评审', 'REQUIREMENT', 'MILESTONE', 'REQUIREMENT', 1, 'PM', 23, '需求基线化'
  UNION ALL SELECT 'DESIGN', '设计', 'DESIGN', 'STAGE', NULL, 10, 'ARCH', 30, '阶段里程碑：设计'
  UNION ALL SELECT 'DES_1', '概要设计', 'DESIGN', 'TASK', 'DESIGN', 5, 'ARCH', 31, '架构与接口设计'
  UNION ALL SELECT 'DES_2', '详细设计', 'DESIGN', 'TASK', 'DESIGN', 5, 'ARCH', 32, '模块与数据库设计'
  UNION ALL SELECT 'DES_3', '设计评审', 'DESIGN', 'MILESTONE', 'DESIGN', 1, 'ARCH', 33, '设计评审通过才可编码'
  UNION ALL SELECT 'CODING', '编码', 'CODING', 'STAGE', NULL, 20, 'DEV', 40, '阶段里程碑：编码'
  UNION ALL SELECT 'COD_1', '编码任务拆分', 'CODING', 'TASK', 'CODING', 2, 'DEV', 41, '按模块拆分开发任务'
  UNION ALL SELECT 'COD_2', '编码实现', 'CODING', 'TASK', 'CODING', 15, 'DEV', 42, '功能开发'
  UNION ALL SELECT 'COD_3', '代码评审', 'CODING', 'MILESTONE', 'CODING', 3, 'DEV', 43, 'MR 评审通过才可合并'
  UNION ALL SELECT 'TESTING', '测试', 'TESTING', 'STAGE', NULL, 10, 'TEST', 50, '阶段里程碑：测试'
  UNION ALL SELECT 'TES_1', '测试用例编写', 'TESTING', 'TASK', 'TESTING', 4, 'TEST', 51, '用例设计'
  UNION ALL SELECT 'TES_2', '集成测试', 'TESTING', 'TASK', 'TESTING', 5, 'TEST', 52, '系统联调与回归'
  UNION ALL SELECT 'TES_3', '缺陷修复与复测', 'TESTING', 'TASK', 'TESTING', 3, 'DEV', 53, 'P0/P1 缺陷必须闭环'
  UNION ALL SELECT 'DEPLOY', '部署与运维', 'DEPLOY', 'STAGE', NULL, 5, 'OPS', 60, '阶段里程碑：部署与运维'
  UNION ALL SELECT 'DEP_1', '部署方案', 'DEPLOY', 'TASK', 'DEPLOY', 2, 'OPS', 61, '环境与回滚方案'
  UNION ALL SELECT 'DEP_2', '上线演练', 'DEPLOY', 'TASK', 'DEPLOY', 2, 'OPS', 62, '预发演练'
  UNION ALL SELECT 'DEP_3', '正式发布', 'DEPLOY', 'MILESTONE', 'DEPLOY', 1, 'OPS', 63, '发布评审通过才发布'
  UNION ALL SELECT 'CLOSURE', '结项/废弃', 'CLOSURE', 'STAGE', NULL, 5, 'PM', 70, '阶段里程碑：结项'
  UNION ALL SELECT 'CLO_1', '验收材料整理', 'CLOSURE', 'TASK', 'CLOSURE', 3, 'PM', 71, '产出物归档'
  UNION ALL SELECT 'CLO_2', '结项评审', 'CLOSURE', 'MILESTONE', 'CLOSURE', 1, 'PM', 72, '结项评审通过才归档'
  UNION ALL SELECT 'CLO_3', '项目归档', 'CLOSURE', 'TASK', 'CLOSURE', 1, 'PM', 73, '归档已审批产出物'
) x ON tp.template_code = 'WBS_SDLC_STD';

-- 模板 2：小迭代（两周一个迭代）
INSERT IGNORE INTO sheet_wbs_template (template_code, template_name, scene, description, is_system)
VALUES ('WBS_ITER', '小迭代 WBS（两周）', '迭代型项目，已有需求池，单迭代快速交付',
        '顺序排期，总工期约 10 个工作日', 1);

INSERT IGNORE INTO sheet_wbs_template_item
  (template_id, item_code, item_name, stage_code, task_type, parent_code, duration_days, role_key, sort, description)
SELECT tp.template_id, x.item_code, x.item_name, x.stage_code, x.task_type, x.parent_code,
       x.duration_days, x.role_key, x.sort, x.description
FROM sheet_wbs_template tp
JOIN (
  SELECT 'IT_1' AS item_code, '需求澄清' AS item_name, 'REQUIREMENT' AS stage_code, 'TASK' AS task_type,
         CAST(NULL AS CHAR) AS parent_code, 1 AS duration_days, 'PM' AS role_key, 10 AS sort,
         '本迭代范围与验收标准对齐' AS description
  UNION ALL SELECT 'IT_2', '开发实现', 'CODING', 'TASK', NULL, 5, 'DEV', 20, '编码与自测'
  UNION ALL SELECT 'IT_3', '联调', 'CODING', 'TASK', NULL, 1, 'DEV', 30, '与上下游联调'
  UNION ALL SELECT 'IT_4', '测试与缺陷修复', 'TESTING', 'TASK', NULL, 2, 'TEST', 40, '用例执行与缺陷闭环'
  UNION ALL SELECT 'IT_5', '发布', 'DEPLOY', 'MILESTONE', NULL, 1, 'OPS', 50, '发布评审通过后上线'
) x ON tp.template_code = 'WBS_ITER';

-- 模板 3：交付实施
INSERT IGNORE INTO sheet_wbs_template (template_code, template_name, scene, description, is_system)
VALUES ('WBS_DELIVERY', '交付实施 WBS', '外部项目交付：现场调研 → 部署 → 培训 → 验收',
        '顺序排期，总工期约 15 天', 1);

INSERT IGNORE INTO sheet_wbs_template_item
  (template_id, item_code, item_name, stage_code, task_type, parent_code, duration_days, role_key, sort, description)
SELECT tp.template_id, x.item_code, x.item_name, x.stage_code, x.task_type, x.parent_code,
       x.duration_days, x.role_key, x.sort, x.description
FROM sheet_wbs_template tp
JOIN (
  SELECT 'DL_1' AS item_code, '现场调研' AS item_name, 'REQUIREMENT' AS stage_code, 'TASK' AS task_type,
         CAST(NULL AS CHAR) AS parent_code, 3 AS duration_days, 'PM' AS role_key, 10 AS sort,
         '环境与业务现状调研' AS description
  UNION ALL SELECT 'DL_2', '环境准备', 'DEPLOY', 'TASK', NULL, 3, 'OPS', 20, '服务器与依赖就绪'
  UNION ALL SELECT 'DL_3', '系统部署', 'DEPLOY', 'TASK', NULL, 4, 'OPS', 30, '安装部署与数据初始化'
  UNION ALL SELECT 'DL_4', '用户培训', 'DEPLOY', 'TASK', NULL, 3, 'PM', 40, '培训与手册交付'
  UNION ALL SELECT 'DL_5', '客户验收', 'CLOSURE', 'MILESTONE', NULL, 2, 'PM', 50, '验收签字'
) x ON tp.template_code = 'WBS_DELIVERY';

-- ------------------------------------------------ 3) 计划体检报告留痕
CREATE TABLE IF NOT EXISTS sheet_plan_review (
  report_id    BIGINT NOT NULL AUTO_INCREMENT,
  project_id   BIGINT NOT NULL,
  mode         VARCHAR(20) NOT NULL COMMENT 'RULE=规则版 AI=大语言模型版',
  score        INT NOT NULL,
  grade        VARCHAR(4) NOT NULL COMMENT 'A/B/C/D',
  summary      VARCHAR(500) NULL,
  issue_count  INT NOT NULL DEFAULT 0,
  blocker_count INT NOT NULL DEFAULT 0,
  major_count  INT NOT NULL DEFAULT 0,
  minor_count  INT NOT NULL DEFAULT 0,
  metrics      JSON NULL COMMENT '体检指标：时间进度/完成进度/逾期数/冲突数…',
  create_by    BIGINT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (report_id), KEY idx_review_project (project_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='计划体检报告';

CREATE TABLE IF NOT EXISTS sheet_plan_review_item (
  item_id      BIGINT NOT NULL AUTO_INCREMENT,
  report_id    BIGINT NOT NULL,
  check_type   VARCHAR(30) NOT NULL COMMENT 'OVERDUE/GATE/BURNDOWN/RESOURCE/PLAN_MISSING',
  severity     VARCHAR(10) NOT NULL COMMENT 'BLOCKER/MAJOR/MINOR',
  object_type  VARCHAR(20) NOT NULL COMMENT 'TASK/STAGE/PROJECT/USER',
  object_id    BIGINT NULL,
  object_name  VARCHAR(200) NULL,
  detail       VARCHAR(500) NULL,
  suggestion   VARCHAR(500) NULL,
  PRIMARY KEY (item_id), KEY idx_review_item (report_id, check_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='计划体检问题清单';

-- ------------------------------------------------ 4) 菜单
INSERT INTO `aoa_sys_menu` (`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT '计划体检', 'DataAnalysis', '/sheet/review', 73, 15, 2, 'C', 1, 'sheet:rule:manage'
WHERE NOT EXISTS (SELECT 1 FROM (SELECT menu_id FROM `aoa_sys_menu` WHERE menu_url = '/sheet/review') x);
