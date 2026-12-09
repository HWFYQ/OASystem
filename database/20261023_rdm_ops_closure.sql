-- ============================================================
-- 研发项目 P3：运维闭环 + 结项归档
--
-- 延续前两步的口径，不破坏既有规矩：
--   1) 发布评审、结项评审都走 P1 的统一评审引擎（rdm_review），
--      review_type 分别为 'RELEASE' / 'CLOSURE'，结论仍由 BLOCKER 清零驱动；
--   2) 沿用 P2「评审卡状态流转」：发布评审没过不许发布，结项评审没过不许归档；
--   3) 未接入的检查项一律记 NA，NA 绝不算通过——没有运维数据就是没接入，
--      不冤枉别人，但也别想拿空气过关；
--   4) 故障讲究闭环：登记、定位、恢复、复盘四步走，只有 CLOSED 才算闭环，
--      「已恢复」不算——恢复了不写根因，下次照样踩；
--   5) 告警必须有人认领，不能只是响过。
-- ============================================================

-- 1. 运维工单：运维动作的最小单元
CREATE TABLE IF NOT EXISTS rdm_ops_ticket (
  ticket_id    bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id   bigint(20) NOT NULL COMMENT '关联 rdm_project.project_id',
  ticket_no    varchar(20) DEFAULT NULL COMMENT '工单号 OPS-00001',
  ticket_type  varchar(20) NOT NULL DEFAULT 'INCIDENT' COMMENT 'INCIDENT故障/CHANGE变更/PROBLEM问题/REQUEST请求',
  title        varchar(200) NOT NULL COMMENT '工单标题',
  description  varchar(2000) DEFAULT NULL COMMENT '详细描述',
  priority     varchar(10) NOT NULL DEFAULT 'P2' COMMENT 'P0/P1/P2/P3',
  status       varchar(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN待处理/PROCESSING处理中/RESOLVED已解决/CLOSED已闭环',
  source       varchar(20) NOT NULL DEFAULT 'MANUAL' COMMENT 'MANUAL人工/ALERT告警转换/WEBHOOK外部推送',
  raise_id     bigint(20) DEFAULT NULL COMMENT '提出人',
  handler_id   bigint(20) DEFAULT NULL COMMENT '处理人',
  incident_id  bigint(20) DEFAULT NULL COMMENT '关联故障 rdm_incident',
  alert_id     bigint(20) DEFAULT NULL COMMENT '来源告警 rdm_alert',
  due_date     date DEFAULT NULL COMMENT '要求完成日期',
  resolve_at   datetime DEFAULT NULL COMMENT '解决时间',
  close_at     datetime DEFAULT NULL COMMENT '闭环时间',
  handle_note  varchar(2000) DEFAULT NULL COMMENT '处理说明',
  create_by    bigint(20) DEFAULT NULL,
  create_time  datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time  datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (ticket_id),
  UNIQUE KEY uk_ticket_no (ticket_no),
  KEY idx_tk_proj (project_id),
  KEY idx_tk_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运维工单';

-- 2. 故障：出了事要写清楚影响、根因、恢复与复盘
CREATE TABLE IF NOT EXISTS rdm_incident (
  incident_id  bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id   bigint(20) NOT NULL COMMENT '关联 rdm_project.project_id',
  incident_no  varchar(20) DEFAULT NULL COMMENT '故障号 INC-00001',
  title        varchar(200) NOT NULL COMMENT '故障标题',
  level        varchar(10) NOT NULL DEFAULT 'P2' COMMENT 'P0/P1/P2/P3',
  status       varchar(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN待处理/MITIGATED已缓解/RESOLVED已恢复/CLOSED已闭环',
  env_id       bigint(20) DEFAULT NULL COMMENT '出故障的环境 rdm_env',
  release_id   bigint(20) DEFAULT NULL COMMENT '引发故障的版本 rdm_release',
  find_at      datetime DEFAULT NULL COMMENT '发现时间',
  recover_at   datetime DEFAULT NULL COMMENT '恢复时间',
  close_at     datetime DEFAULT NULL COMMENT '闭环时间',
  duration_min int(11) NOT NULL DEFAULT 0 COMMENT '影响时长(分钟)',
  impact       varchar(1000) DEFAULT NULL COMMENT '影响范围',
  root_cause   varchar(2000) DEFAULT NULL COMMENT '根因分析',
  solution     varchar(2000) DEFAULT NULL COMMENT '解决方案',
  review_id    bigint(20) DEFAULT NULL COMMENT '复盘评审 rdm_review',
  owner_id     bigint(20) DEFAULT NULL COMMENT '故障负责人',
  create_by    bigint(20) DEFAULT NULL,
  create_time  datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time  datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (incident_id),
  UNIQUE KEY uk_incident_no (incident_no),
  KEY idx_inc_proj (project_id),
  KEY idx_inc_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='线上故障';

-- 3. 告警：外部监控推来的动静，必须有人认领
CREATE TABLE IF NOT EXISTS rdm_alert (
  alert_id    bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id  bigint(20) DEFAULT NULL COMMENT '识别到的项目',
  alert_no    varchar(20) DEFAULT NULL COMMENT '告警号 ALR-00001',
  source      varchar(20) NOT NULL DEFAULT 'MANUAL' COMMENT 'PROMETHEUS/ZABBIX/ELK/MANUAL/MONITOR',
  alert_key   varchar(120) DEFAULT NULL COMMENT '告警标识，用于去重',
  level       varchar(20) NOT NULL DEFAULT 'MAJOR' COMMENT 'CRITICAL/MAJOR/MINOR/INFO',
  title       varchar(200) NOT NULL COMMENT '告警标题',
  content     varchar(1000) DEFAULT NULL COMMENT '告警内容',
  status      varchar(20) NOT NULL DEFAULT 'FIRING' COMMENT 'FIRING触发中/ACKED已认领/RESOLVED已恢复',
  fire_at     datetime DEFAULT NULL COMMENT '触发时间',
  ack_at      datetime DEFAULT NULL COMMENT '认领时间',
  resolve_at  datetime DEFAULT NULL COMMENT '恢复时间',
  ack_by      bigint(20) DEFAULT NULL COMMENT '认领人',
  ticket_id   bigint(20) DEFAULT NULL COMMENT '转出的工单 rdm_ops_ticket',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (alert_id),
  UNIQUE KEY uk_alert_no (alert_no),
  KEY idx_al_proj (project_id),
  KEY idx_al_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='运维告警';

-- 4. 结项：总结、经验、教训、遗留问题，外加结项评审与归档
CREATE TABLE IF NOT EXISTS rdm_closure (
  closure_id   bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id   bigint(20) NOT NULL COMMENT '关联 rdm_project.project_id',
  closure_no   varchar(20) DEFAULT NULL COMMENT '结项单号 CLO-00001',
  title        varchar(200) DEFAULT NULL COMMENT '结项标题',
  summary      varchar(4000) DEFAULT NULL COMMENT '项目总结',
  gain         varchar(2000) DEFAULT NULL COMMENT '经验',
  loss         varchar(2000) DEFAULT NULL COMMENT '教训',
  leftover     varchar(2000) DEFAULT NULL COMMENT '遗留问题',
  status       varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT草稿/REVIEWING评审中/APPROVED已通过/ARCHIVED已归档',
  closure_date date DEFAULT NULL COMMENT '结项日期',
  review_id    bigint(20) DEFAULT NULL COMMENT '结项评审 rdm_review',
  archive_at   datetime DEFAULT NULL COMMENT '归档时间',
  create_by    bigint(20) DEFAULT NULL,
  create_time  datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time  datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (closure_id),
  UNIQUE KEY uk_closure_no (closure_no),
  KEY idx_cl_proj (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目结项';

-- 5. 部署运维阶段准出：发布要评审、故障与工单要闭环
INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'release_review_passed', '发布评审已通过', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DEPLOY';

INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'incident_cleared', '重大故障已闭环', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DEPLOY';

INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'ticket_closed', '运维工单已闭环', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DEPLOY';

-- 告警噪音大，设为非必需：影响准出结论的可选项，但不阻断
INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'alert_cleared', '严重告警已认领', 0
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DEPLOY';

-- 6. 结项阶段准出：报告、评审、产出物归档，三样齐全才能结项
INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'closure_report', '结项报告已归档', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'CLOSURE';

INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'closure_review_passed', '结项评审已通过', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'CLOSURE';

INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'deliverable_archived', '阶段产出物已归档', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'CLOSURE';

-- 7. 权限点
INSERT IGNORE INTO aoa_permission (permission_code, permission_name, module, description)
VALUES ('rdm:ops:read', '运维闭环-查看', 'rdm', '研发项目-运维闭环-查看'),
       ('rdm:ops:write', '运维闭环-编辑', 'rdm', '研发项目-运维闭环-编辑'),
       ('rdm:closure:read', '结项归档-查看', 'rdm', '研发项目-结项归档-查看'),
       ('rdm:closure:write', '结项归档-编辑', 'rdm', '研发项目-结项归档-编辑');

-- 8. 菜单：运维闭环 / 结项归档（挂在「研发项目管理」73 下，排在部署运维之后）
SET @exist_ops = (SELECT COUNT(*) FROM aoa_sys_menu WHERE menu_url = '/rdm/ops');
UPDATE aoa_sys_menu SET sort_id = sort_id + 1 WHERE parent_id = 73 AND sort_id >= 19 AND @exist_ops = 0;
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '运维闭环', 'Warning', '/rdm/ops', 73, 19, 2, 'C', 'true', 'rdm:ops:read'
FROM DUAL WHERE @exist_ops = 0;

SET @exist_cl = (SELECT COUNT(*) FROM aoa_sys_menu WHERE menu_url = '/rdm/closure');
UPDATE aoa_sys_menu SET sort_id = sort_id + 1 WHERE parent_id = 73 AND sort_id >= 20 AND @exist_cl = 0;
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '结项归档', 'FolderChecked', '/rdm/closure', 73, 20, 2, 'C', 'true', 'rdm:closure:read'
FROM DUAL WHERE @exist_cl = 0;

-- 9. 权限挂到已有研发角色
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT rp.role_id, p.permission_id
FROM aoa_role_permission rp
JOIN aoa_permission src ON src.permission_id = rp.permission_id
JOIN aoa_permission p ON p.permission_code IN
     ('rdm:ops:read', 'rdm:ops:write', 'rdm:closure:read', 'rdm:closure:write')
WHERE src.permission_code = 'rdm:requirement:write';

-- ============================================================
-- 验证
-- ============================================================
SELECT s.stage_code, c.check_key, c.check_name, c.required
FROM rdm_gate_check c
JOIN rdm_gate g ON g.gate_id = c.gate_id
JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE s.stage_code IN ('DEPLOY', 'CLOSURE') AND g.gate_type = 'EXIT'
ORDER BY s.stage_code, c.check_id;

SELECT menu_id, parent_id, menu_name, menu_url, sort_id FROM aoa_sys_menu
WHERE parent_id = 73 ORDER BY sort_id;

SELECT r.role_name, p.permission_code
FROM aoa_role_permission rp
JOIN aoa_role_ r ON r.role_id = rp.role_id
JOIN aoa_permission p ON p.permission_id = rp.permission_id
WHERE p.permission_code IN ('rdm:ops:read', 'rdm:ops:write', 'rdm:closure:read', 'rdm:closure:write')
ORDER BY r.role_id, p.permission_code;
