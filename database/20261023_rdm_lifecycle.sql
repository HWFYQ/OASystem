-- 研发项目生命周期：阶段 / 门禁 / 产出物 / 追溯链（SDLC 底座）
-- 设计口径见 docs/：七阶段（计划→需求→设计→编码→测试→部署运维→结项）
--
-- 核心约定：
--   1) 产出物 = 结构化业务记录 + 附件 + 审批痕迹，缺一不算有效产出；
--   2) 门禁条件必须是系统可验证的事实（查得到记录），不是主观打勾；
--   3) OA 流程只负责"谁签字"，业务事实落在这几张表里。
--
-- 注意：阶段/门禁/检查项模板在 RdmStageService 的 STAGE_TEMPLATE 常量里有一份副本，
--       新增阶段需两处同步（后续可抽到字典表）。

/* ---------------- 1. 阶段实例 ---------------- */
CREATE TABLE IF NOT EXISTS `rdm_stage` (
  `stage_id`     bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id`   bigint(20) NOT NULL COMMENT '所属项目',
  `stage_code`   varchar(32) NOT NULL COMMENT 'PLAN/REQUIREMENT/DESIGN/CODING/TESTING/DEPLOY/CLOSURE',
  `stage_name`   varchar(64) NOT NULL COMMENT '阶段名称',
  `seq`          int(11) NOT NULL DEFAULT '0' COMMENT '顺序',
  `owner_id`     bigint(20) DEFAULT NULL COMMENT '阶段负责人',
  `plan_start`   date DEFAULT NULL COMMENT '计划开始',
  `plan_end`     date DEFAULT NULL COMMENT '计划结束',
  `actual_start` date DEFAULT NULL COMMENT '实际开始',
  `actual_end`   date DEFAULT NULL COMMENT '实际结束',
  `status`       varchar(20) NOT NULL DEFAULT 'NOT_STARTED' COMMENT 'NOT_STARTED/DOING/GATE_PENDING/PASSED/BLOCKED/SKIPPED',
  `progress`     int(11) NOT NULL DEFAULT '0' COMMENT '阶段进度 0-100',
  `remark`       varchar(500) DEFAULT NULL COMMENT '备注',
  `create_by`    bigint(20) DEFAULT NULL,
  `create_time`  datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`  datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`stage_id`),
  UNIQUE KEY `uk_stage_proj_code` (`project_id`,`stage_code`),
  KEY `idx_stage_proj` (`project_id`,`seq`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='研发项目生命周期阶段';

/* ---------------- 2. 阶段门禁 ---------------- */
CREATE TABLE IF NOT EXISTS `rdm_gate` (
  `gate_id`     bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `stage_id`    bigint(20) NOT NULL COMMENT '所属阶段',
  `project_id`  bigint(20) NOT NULL COMMENT '冗余项目ID，便于统计',
  `gate_type`   varchar(20) NOT NULL COMMENT 'ENTRY准入/EXIT准出',
  `gate_name`   varchar(64) NOT NULL COMMENT '门禁名称',
  `status`      varchar(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PASS/PASS_WITH_ISSUE/REJECT/NA',
  `conclusion`  varchar(500) DEFAULT NULL COMMENT '门禁结论说明',
  `decided_by`  bigint(20) DEFAULT NULL COMMENT '门禁决策人',
  `decided_at`  datetime DEFAULT NULL COMMENT '决策时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`gate_id`),
  UNIQUE KEY `uk_gate_stage_type` (`stage_id`,`gate_type`),
  KEY `idx_gate_proj` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='阶段门禁';

/* ---------------- 3. 门禁检查项（系统可验证的事实） ---------------- */
CREATE TABLE IF NOT EXISTS `rdm_gate_check` (
  `check_id`    bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `gate_id`     bigint(20) NOT NULL COMMENT '所属门禁',
  `check_key`   varchar(50) NOT NULL COMMENT '校验标识，与后端校验器一一对应',
  `check_name`  varchar(200) NOT NULL COMMENT '检查项名称',
  `required`    tinyint(4) NOT NULL DEFAULT '1' COMMENT '是否必过：1必过 0可放行',
  `result`      varchar(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PASS/FAIL/NA',
  `evidence`    varchar(500) DEFAULT NULL COMMENT '证据摘要，如"需求12条/已通过12条"',
  `checked_at`  datetime DEFAULT NULL COMMENT '最近校验时间',
  PRIMARY KEY (`check_id`),
  UNIQUE KEY `uk_check_gate_key` (`gate_id`,`check_key`),
  KEY `idx_check_gate` (`gate_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='门禁检查项';

/* ---------------- 4. 阶段产出物 ---------------- */
CREATE TABLE IF NOT EXISTS `rdm_deliverable` (
  `deliverable_id`   bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id`       bigint(20) NOT NULL COMMENT '所属项目',
  `stage_id`         bigint(20) NOT NULL COMMENT '所属阶段',
  `deliverable_type` varchar(32) NOT NULL COMMENT '产出物类型：PLAN_BOOK/WBS/REQ_SPEC/DESIGN_DOC/TEST_REPORT...',
  `name`             varchar(200) NOT NULL COMMENT '产出物名称',
  `biz_type`         varchar(32) DEFAULT NULL COMMENT '关联业务主体类型：REQUIREMENT/RELEASE/TEST_PLAN...',
  `biz_id`           bigint(20) DEFAULT NULL COMMENT '关联业务主体ID（结构化记录）',
  `file_id`          bigint(20) DEFAULT NULL COMMENT '主附件 aoa_file_list.file_id',
  `file_ids`         varchar(500) DEFAULT NULL COMMENT '附加附件ID，逗号分隔',
  `process_id`       bigint(20) DEFAULT NULL COMMENT 'OA审批实例 aoa_process.process_id（审批痕迹）',
  `owner_id`         bigint(20) DEFAULT NULL COMMENT '责任人',
  `submit_at`        datetime DEFAULT NULL COMMENT '提交时间',
  `approve_at`       datetime DEFAULT NULL COMMENT '审批通过时间',
  `status`           varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SUBMITTED/APPROVED/REJECTED',
  `is_mandatory`     tinyint(4) NOT NULL DEFAULT '1' COMMENT '是否门禁必需产出',
  `remark`           varchar(500) DEFAULT NULL COMMENT '说明',
  `create_by`        bigint(20) DEFAULT NULL,
  `create_time`      datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`      datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`deliverable_id`),
  KEY `idx_dlv_proj` (`project_id`),
  KEY `idx_dlv_stage` (`stage_id`),
  KEY `idx_dlv_biz` (`biz_type`,`biz_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='阶段产出物';

/* ---------------- 5. 通用追溯链 ---------------- */
CREATE TABLE IF NOT EXISTS `rdm_trace_link` (
  `link_id`      bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id`   bigint(20) NOT NULL COMMENT '所属项目',
  `source_type`  varchar(32) NOT NULL COMMENT '源对象类型：REQ/DESIGN/TASK/MR/COMMIT/CASE/BUG/RELEASE',
  `source_id`    bigint(20) NOT NULL COMMENT '源对象ID',
  `target_type`  varchar(32) NOT NULL COMMENT '目标对象类型',
  `target_id`    bigint(20) NOT NULL COMMENT '目标对象ID',
  `link_type`    varchar(20) NOT NULL DEFAULT 'RELATE' COMMENT 'RELATE/DECOMPOSE/IMPLEMENT/VERIFY/FIX/COVER',
  `create_by`    bigint(20) DEFAULT NULL,
  `create_time`  datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`link_id`),
  UNIQUE KEY `uk_trace_pair` (`project_id`,`source_type`,`source_id`,`target_type`,`target_id`,`link_type`),
  KEY `idx_trace_src` (`project_id`,`source_type`,`source_id`),
  KEY `idx_trace_tgt` (`project_id`,`target_type`,`target_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='研发对象追溯链';

/* ============================================================
   存量项目初始化：7 阶段 + 准入/准出门禁 + 检查项（幂等，可重复执行）
   ============================================================ */

-- 1) 阶段（不存在才插）
INSERT INTO rdm_stage (project_id, stage_code, stage_name, seq, create_by)
SELECT p.project_id, t.stage_code, t.stage_name, t.seq, p.manager_user_id
FROM rdm_project p
JOIN (SELECT 'PLAN' stage_code, '计划与立项' stage_name, 1 seq
      UNION ALL SELECT 'REQUIREMENT', '需求分析', 2
      UNION ALL SELECT 'DESIGN',      '设计',     3
      UNION ALL SELECT 'CODING',      '编码',     4
      UNION ALL SELECT 'TESTING',     '测试',     5
      UNION ALL SELECT 'DEPLOY',      '部署与运维', 6
      UNION ALL SELECT 'CLOSURE',     '结项/废弃', 7) t
WHERE NOT EXISTS (
  SELECT 1 FROM rdm_stage s WHERE s.project_id = p.project_id AND s.stage_code = t.stage_code
);

-- 2) 准出门禁（每个阶段一个）
INSERT INTO rdm_gate (stage_id, project_id, gate_type, gate_name)
SELECT s.stage_id, s.project_id, 'EXIT', CONCAT(s.stage_name, '准出')
FROM rdm_stage s
WHERE NOT EXISTS (
  SELECT 1 FROM rdm_gate g WHERE g.stage_id = s.stage_id AND g.gate_type = 'EXIT'
);

-- 3) 准入门禁（首阶段不需要）
INSERT INTO rdm_gate (stage_id, project_id, gate_type, gate_name)
SELECT s.stage_id, s.project_id, 'ENTRY', CONCAT(s.stage_name, '准入')
FROM rdm_stage s
WHERE s.seq > 1 AND NOT EXISTS (
  SELECT 1 FROM rdm_gate g WHERE g.stage_id = s.stage_id AND g.gate_type = 'ENTRY'
);

-- 4) 准入检查项：上一阶段准出已通过
INSERT INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'prev_gate_passed', '上一阶段准出已通过', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'ENTRY'
  AND NOT EXISTS (SELECT 1 FROM rdm_gate_check c
                  WHERE c.gate_id = g.gate_id AND c.check_key = 'prev_gate_passed');

-- 5) 准出检查项（只登记当前系统里可验证的事实；设计/部署等尚未建设的部分留空，后续追加）
INSERT INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, t.check_key, t.check_name, t.required
FROM rdm_gate g
JOIN rdm_stage s ON s.stage_id = g.stage_id
JOIN (
  SELECT 'PLAN' stage_code, 'setup_approved' check_key, '立项单已审批通过' check_name, 1 required
  UNION ALL SELECT 'PLAN', 'budget_ready',   '目标成本已编制',   1
  UNION ALL SELECT 'PLAN', 'team_ready',     '项目团队已组建',   0
  UNION ALL SELECT 'REQUIREMENT', 'req_approved',  '需求已评审通过',     1
  UNION ALL SELECT 'REQUIREMENT', 'req_criteria',  '需求验收标准齐备',   1
  UNION ALL SELECT 'REQUIREMENT', 'req_baseline',  '需求基线已冻结',     0
  UNION ALL SELECT 'CODING',      'repo_bound',    '代码仓库已绑定',     1
  UNION ALL SELECT 'CODING',      'commit_linked', '需求已关联代码提交', 1
  UNION ALL SELECT 'TESTING',     'case_ready',    '测试用例已编写',     1
  UNION ALL SELECT 'TESTING',     'case_executed', '测试用例已执行',     1
  UNION ALL SELECT 'TESTING',     'bug_blocker_clear', 'BLOCKER 缺陷已清零', 1
  UNION ALL SELECT 'DEPLOY',      'release_created',   '版本发布记录已建立', 1
  UNION ALL SELECT 'CLOSURE',     'accept_passed',     '项目验收已通过',     1
) t ON t.stage_code = s.stage_code
WHERE g.gate_type = 'EXIT'
  AND NOT EXISTS (SELECT 1 FROM rdm_gate_check c
                  WHERE c.gate_id = g.gate_id AND c.check_key = t.check_key);

-- 执行验证
SELECT s.project_id, s.seq, s.stage_code, s.stage_name, s.status FROM rdm_stage s ORDER BY s.project_id, s.seq;
SELECT COUNT(*) AS gate_count FROM rdm_gate;
SELECT COUNT(*) AS check_count FROM rdm_gate_check;
