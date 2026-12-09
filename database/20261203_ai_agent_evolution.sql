-- ============================================================
-- AI 办公演进四件套（2026-12-03）
--
-- 1) aoa_ai_playbook          经验快路径：成功的"意图→工具序列"沉淀
-- 2) aoa_ai_execution_trace   执行 Trace：模型/prompt/工具/产物串成时间轴
-- 3) aoa_ai_work_plan         统一工作编排：今日工作安排与优先级
-- 4) aoa_ai_trigger 扩展事件源：超时待办/频繁请假/逾期任务/积压审批
--    说明：aoa_ai_trigger 表已存在，事件类型用 trigger_type 区分即可，无需改表
--
-- 全部幂等，可重复执行
-- ============================================================

-- ---------- 1. 经验快路径 Playbook ----------
CREATE TABLE IF NOT EXISTS aoa_ai_playbook (
  playbook_id BIGINT NOT NULL AUTO_INCREMENT,
  intent_key VARCHAR(120) NOT NULL COMMENT '意图归一化的键：从用户消息提取的动词+对象',
  intent_sample VARCHAR(300) DEFAULT NULL COMMENT '首次命中的用户原话样例',
  tool_sequence TEXT NOT NULL COMMENT '工具调用序列 JSON：[{tool,args}]',
  answer_template MEDIUMTEXT DEFAULT NULL COMMENT '成功回答模板',
  hit_count INT NOT NULL DEFAULT 1 COMMENT '命中次数',
  success_count INT NOT NULL DEFAULT 1 COMMENT '成功执行次数',
  last_user_id BIGINT DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (playbook_id),
  UNIQUE KEY uk_intent (intent_key),
  KEY idx_hot (hit_count DESC, success_count DESC)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 经验快路径：成功任务沉淀为可复用 Playbook';

-- ---------- 2. 执行 Trace 回放 ----------
CREATE TABLE IF NOT EXISTS aoa_ai_execution_trace (
  trace_id BIGINT NOT NULL AUTO_INCREMENT,
  execution_id VARCHAR(36) NOT NULL,
  user_id BIGINT NOT NULL,
  seq INT NOT NULL,
  phase VARCHAR(30) NOT NULL COMMENT 'START/MODEL/TOOL/CONFIRM/EXECUTE/ARTIFACT/FAIL/END',
  title VARCHAR(200) NOT NULL,
  detail MEDIUMTEXT DEFAULT NULL COMMENT '结构化详情 JSON',
  duration_ms BIGINT DEFAULT 0,
  model VARCHAR(80) DEFAULT NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (trace_id),
  KEY idx_exec (execution_id, seq),
  KEY idx_user (user_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 执行时间轴：每个阶段一条，支持回放';

-- ---------- 3. 统一工作编排 ----------
CREATE TABLE IF NOT EXISTS aoa_ai_work_plan (
  plan_id BIGINT NOT NULL AUTO_INCREMENT,
  user_id BIGINT NOT NULL,
  plan_date DATE NOT NULL,
  plan_json MEDIUMTEXT NOT NULL COMMENT '排序后的工作安排 JSON',
  summary VARCHAR(500) DEFAULT NULL COMMENT 'AI 生成的一句话重点',
  item_count INT NOT NULL DEFAULT 0,
  source_count INT NOT NULL DEFAULT 0 COMMENT '聚合的数据源数量',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (plan_id),
  UNIQUE KEY uk_user_date (user_id, plan_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 统一工作编排：今日该做什么';

-- ---------- 4. 事件触发的主动任务：权限点 ----------
INSERT IGNORE INTO aoa_permission (permission_code, permission_name, module, description)
VALUES ('ai:proactive:view', 'AI主动任务', 'ai', '查看事件触发的AI主动分析与工作编排');

INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code = 'ai:proactive:view';

-- ---------- 校验 ----------
SHOW TABLES LIKE 'aoa_ai_%';
SELECT permission_code, permission_name FROM aoa_permission WHERE permission_code = 'ai:proactive:view';
