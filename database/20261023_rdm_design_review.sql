-- ============================================================
-- SDLC 第二步（P1）：设计文档 + 统一评审引擎
-- 依赖：20261023_rdm_lifecycle.sql（rdm_stage / rdm_gate / rdm_gate_check / rdm_deliverable / rdm_trace_link）
-- 可重复执行
-- ============================================================

SET NAMES utf8mb4;

-- 1. 设计文档（分类型、含版本）
CREATE TABLE IF NOT EXISTS rdm_design (
  design_id     bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id    bigint(20) NOT NULL COMMENT '项目 rdm_project',
  design_code   varchar(40)  DEFAULT NULL COMMENT '设计编号 DES-00001',
  title         varchar(200) NOT NULL COMMENT '设计标题',
  design_type   varchar(20)  NOT NULL DEFAULT 'ARCH' COMMENT 'ARCH架构/HLD概要/LLD详细/API接口/DB数据库/UI界面/OTHER其他',
  content       longtext COMMENT '设计正文',
  file_id       bigint(20)  DEFAULT NULL COMMENT '主附件 aoa_file_list.file_id',
  version       varchar(20)  NOT NULL DEFAULT 'V1.0' COMMENT '当前版本',
  status        varchar(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT草稿/REVIEWING评审中/APPROVED已审批/REJECTED已驳回/OBSOLETE已作废',
  owner_id      bigint(20)  DEFAULT NULL COMMENT '设计负责人',
  stage_id      bigint(20)  DEFAULT NULL COMMENT '所属阶段 rdm_stage',
  review_id     bigint(20)  DEFAULT NULL COMMENT '最新评审 rdm_review',
  approve_at    datetime     DEFAULT NULL COMMENT '审批通过时间',
  remark        varchar(500) DEFAULT NULL,
  create_by     bigint(20)  DEFAULT NULL,
  create_time   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   datetime     DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (design_id),
  UNIQUE KEY uk_design_code (design_code),
  KEY idx_design_project (project_id),
  KEY idx_design_status (status),
  KEY idx_design_type (design_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设计文档';

-- 2. 设计版本快照（每次改版留一份，可回溯）
CREATE TABLE IF NOT EXISTS rdm_design_version (
  version_id   bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  design_id    bigint(20) NOT NULL COMMENT '设计 rdm_design',
  version      varchar(20) NOT NULL COMMENT '版本号 V1.0',
  content      longtext COMMENT '版本正文快照',
  file_id      bigint(20) DEFAULT NULL COMMENT '版本附件',
  change_note  varchar(500) DEFAULT NULL COMMENT '变更说明',
  create_by    bigint(20) DEFAULT NULL,
  create_time  datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (version_id),
  UNIQUE KEY uk_design_version (design_id, version),
  KEY idx_version_design (design_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设计文档版本';

-- 3. 统一评审（设计/需求/用例/发布/结项共用；旧 rdm_project_review、rdm_requirement_review 保留不动）
CREATE TABLE IF NOT EXISTS rdm_review (
  review_id     bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id    bigint(20) NOT NULL COMMENT '项目 rdm_project',
  review_type   varchar(20)  NOT NULL COMMENT 'DESIGN设计/REQ需求/CASE用例/RELEASE发布/CLOSURE结项/CODE代码',
  target_type   varchar(20)  DEFAULT NULL COMMENT '评审对象类型 DESIGN/REQ/CASE/RELEASE',
  target_id     bigint(20)   DEFAULT NULL COMMENT '评审对象ID',
  title         varchar(200) NOT NULL COMMENT '评审主题',
  round         int(11)      NOT NULL DEFAULT 1 COMMENT '评审轮次',
  status        varchar(20)  NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN进行中/CLOSED已结束',
  conclusion    varchar(20)  DEFAULT NULL COMMENT 'PASS通过/PASS_WITH_ISSUE带条件通过/REJECT不通过',
  reviewer_ids  varchar(500) DEFAULT NULL COMMENT '评审人，逗号分隔 aoa_user.user_id',
  review_at     datetime     DEFAULT NULL COMMENT '评审日期',
  closed_at     datetime     DEFAULT NULL COMMENT '结束时间',
  remark        varchar(500) DEFAULT NULL,
  create_by     bigint(20)   DEFAULT NULL,
  create_time   datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   datetime     DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (review_id),
  KEY idx_review_project (project_id),
  KEY idx_review_target (target_type, target_id),
  KEY idx_review_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='统一评审';

-- 4. 评审问题项：评审结论由 BLOCKER 是否清零驱动，而不是让人直接点"通过"
CREATE TABLE IF NOT EXISTS rdm_review_item (
  item_id     bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  review_id   bigint(20) NOT NULL COMMENT '评审 rdm_review',
  content     varchar(1000) NOT NULL COMMENT '问题内容',
  severity    varchar(20) NOT NULL DEFAULT 'MAJOR' COMMENT 'BLOCKER阻塞/MAJOR重要/MINOR一般/SUGGEST建议',
  status      varchar(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN待处理/RESOLVED已处理/CLOSED已关闭/WAVED已豁免',
  raise_by    bigint(20) DEFAULT NULL COMMENT '提出人',
  handler_id  bigint(20) DEFAULT NULL COMMENT '处理人',
  due_date    date DEFAULT NULL COMMENT '要求解决日期',
  handle_note varchar(1000) DEFAULT NULL COMMENT '处理说明',
  handle_at   datetime DEFAULT NULL COMMENT '处理时间',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (item_id),
  KEY idx_item_review (review_id),
  KEY idx_item_severity (severity, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='评审问题项';

-- 5. 评审留痕
CREATE TABLE IF NOT EXISTS rdm_review_log (
  log_id      bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  review_id   bigint(20) NOT NULL COMMENT '评审 rdm_review',
  action      varchar(40) NOT NULL COMMENT 'CREATE/ADD_ITEM/RESOLVE/CLOSE/WAVE/CONCLUDE/REJECT/REOPEN',
  operator_id bigint(20) DEFAULT NULL COMMENT '操作人',
  remark      varchar(500) DEFAULT NULL COMMENT '说明',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (log_id),
  KEY idx_log_review (review_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='评审留痕';

-- 6. 为设计阶段补准出门禁检查项（三条全部是系统可验证的事实）
INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'design_approved', '设计文档已审批', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DESIGN';

INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'design_review_passed', '设计评审已通过（BLOCKER 项清零）', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DESIGN';

INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'req_design_coverage', '需求已被设计全部覆盖', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DESIGN';

-- 7. 权限（菜单在 aoa_menu 里由页面挂载后单独登记，这里先补权限点）
INSERT IGNORE INTO aoa_permission (permission_code, permission_name, module, description)
VALUES ('rdm:design:read', '设计文档-查看', 'rdm', '研发项目-设计文档-查看'),
       ('rdm:design:write', '设计文档-编辑', 'rdm', '研发项目-设计文档-编辑');

-- 8. 菜单：设计文档（挂在「研发项目管理」73 下，排在需求管理之后）
SET @menu_exist = (SELECT COUNT(*) FROM aoa_sys_menu WHERE menu_url = '/rdm/design');
UPDATE aoa_sys_menu SET sort_id = sort_id + 1 WHERE parent_id = 73 AND sort_id >= 16 AND @menu_exist = 0;
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '设计文档', 'EditPen', '/rdm/design', 73, 16, 2, 'C', 'true', 'rdm:design:read'
FROM DUAL WHERE @menu_exist = 0;

-- 9. 权限挂到已有研发角色（与需求读写权限保持一致）
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT rp.role_id, p.permission_id
FROM aoa_role_permission rp
JOIN aoa_permission src ON src.permission_id = rp.permission_id
JOIN aoa_permission p ON p.permission_code IN ('rdm:design:read', 'rdm:design:write')
WHERE src.permission_code = 'rdm:requirement:write';

-- ============================================================
-- 验证
-- ============================================================
SELECT menu_id, parent_id, menu_name, menu_url, sort_id FROM aoa_sys_menu
WHERE parent_id = 73 ORDER BY sort_id;

SELECT r.role_name, p.permission_code
FROM aoa_role_permission rp
JOIN aoa_role_ r ON r.role_id = rp.role_id
JOIN aoa_permission p ON p.permission_id = rp.permission_id
WHERE p.permission_code IN ('rdm:design:read', 'rdm:design:write')
ORDER BY r.role_id, p.permission_code;

SELECT table_name, table_comment FROM information_schema.tables
WHERE table_schema = 'oasys' AND table_name IN
  ('rdm_design','rdm_design_version','rdm_review','rdm_review_item','rdm_review_log')
ORDER BY table_name;

SELECT s.stage_code, c.check_key, c.required
FROM rdm_gate_check c
JOIN rdm_gate g ON g.gate_id = c.gate_id
JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE s.stage_code = 'DESIGN'
ORDER BY c.check_id;
