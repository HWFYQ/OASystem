-- ============================================================
-- 研发项目 P2：合并请求 + 代码评审 + 环境 + 部署 + 外部事件
--
-- 设计口径（延续 P0/P1，不要破坏）：
--   1) 代码评审不另起炉灶，复用 P1 的统一评审引擎 rdm_review（review_type='CODE'），
--      结论同样由 rdm_review_item 的 BLOCKER 全部闭环驱动；
--   2) 评审卡合并：没有通过的评审结论，不允许把 MR 标记为已合并；
--   3) 门禁只认系统里的事实：没有 MR 记录就是"未接入"(NA)，NA 绝不算通过；
--   4) 外部世界推来的事件一律留痕，处理不了也要记下来，不静默丢弃。
-- ============================================================

-- 1. 合并请求（MR）
CREATE TABLE IF NOT EXISTS rdm_merge_request (
  mr_id         bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id    bigint(20) NOT NULL COMMENT '关联 rdm_project.project_id',
  repo_id       bigint(20) DEFAULT NULL COMMENT '关联 rdm_git_repo.repo_id',
  mr_no         varchar(20) DEFAULT NULL COMMENT 'MR 编号 MR-00001',
  title         varchar(200) NOT NULL COMMENT '标题',
  description   varchar(2000) DEFAULT NULL COMMENT '变更说明',
  source_branch varchar(120) NOT NULL COMMENT '源分支',
  target_branch varchar(120) NOT NULL COMMENT '目标分支',
  status        varchar(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/MERGED/CLOSED',
  author_id     bigint(20) DEFAULT NULL COMMENT '提交人',
  reviewer_ids  varchar(200) DEFAULT NULL COMMENT '评审人(逗号分隔 user_id)',
  review_id     bigint(20) DEFAULT NULL COMMENT '关联统一评审 rdm_review.review_id',
  external_id   varchar(60) DEFAULT NULL COMMENT '外部平台 MR 编号',
  external_url  varchar(255) DEFAULT NULL COMMENT '外部平台访问地址',
  commit_count  int(11) NOT NULL DEFAULT 0 COMMENT '提交数',
  files_changed int(11) NOT NULL DEFAULT 0 COMMENT '改动文件数',
  additions     int(11) NOT NULL DEFAULT 0 COMMENT '新增行数',
  deletions     int(11) NOT NULL DEFAULT 0 COMMENT '删除行数',
  merge_at      datetime DEFAULT NULL COMMENT '合并时间',
  create_by     bigint(20) DEFAULT NULL,
  create_time   datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (mr_id),
  UNIQUE KEY uk_mr_no (mr_no),
  KEY idx_mr_proj (project_id),
  KEY idx_mr_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合并请求(MR)';

-- 2. 部署环境
CREATE TABLE IF NOT EXISTS rdm_env (
  env_id     bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id bigint(20) NOT NULL COMMENT '关联 rdm_project.project_id',
  env_code   varchar(20) NOT NULL COMMENT 'DEV/TEST/UAT/PROD',
  env_name   varchar(60) NOT NULL COMMENT '环境名称',
  host_url   varchar(255) DEFAULT NULL COMMENT '访问地址',
  status     varchar(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE/MAINTAIN',
  sort_no    int(11) NOT NULL DEFAULT 0 COMMENT '排序(开发→测试→预发→生产)',
  remark     varchar(500) DEFAULT NULL COMMENT '说明',
  create_by  bigint(20) DEFAULT NULL,
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (env_id),
  UNIQUE KEY uk_env (project_id, env_code),
  KEY idx_env_proj (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='部署环境';

-- 3. 部署记录
CREATE TABLE IF NOT EXISTS rdm_deploy (
  deploy_id   bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id  bigint(20) NOT NULL COMMENT '关联 rdm_project.project_id',
  env_id      bigint(20) NOT NULL COMMENT '关联 rdm_env.env_id',
  release_id  bigint(20) DEFAULT NULL COMMENT '关联 rdm_release.release_id',
  deploy_no   varchar(20) DEFAULT NULL COMMENT '部署单号 DEP-00001',
  title       varchar(200) DEFAULT NULL COMMENT '部署说明',
  commit_sha  varchar(40) DEFAULT NULL COMMENT '部署的提交',
  status      varchar(20) NOT NULL DEFAULT 'RUNNING' COMMENT 'RUNNING/SUCCESS/FAILED/ROLLBACK',
  operator_id bigint(20) DEFAULT NULL COMMENT '操作人',
  start_time  datetime DEFAULT NULL COMMENT '开始时间',
  finish_time datetime DEFAULT NULL COMMENT '结束时间',
  duration_sec int(11) NOT NULL DEFAULT 0 COMMENT '耗时(秒)',
  log_text    varchar(2000) DEFAULT NULL COMMENT '部署日志摘要',
  create_by   bigint(20) DEFAULT NULL,
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (deploy_id),
  UNIQUE KEY uk_deploy_no (deploy_no),
  KEY idx_deploy_proj (project_id),
  KEY idx_deploy_env (env_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='部署记录';

-- 4. 外部事件留痕：CI / Git 平台 / 手工触发，先记下来再处理
CREATE TABLE IF NOT EXISTS rdm_webhook_event (
  event_id    bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id  bigint(20) DEFAULT NULL COMMENT '识别到的项目',
  repo_id     bigint(20) DEFAULT NULL COMMENT '识别到的仓库',
  source      varchar(20) NOT NULL DEFAULT 'GITEE' COMMENT 'GITEE/GITHUB/GITEA/MANUAL',
  event_type  varchar(30) NOT NULL COMMENT 'PUSH/MR/TAG/ISSUE/DEPLOY',
  delivery_id varchar(80) DEFAULT NULL COMMENT '平台投递ID, 用于去重',
  summary     varchar(500) DEFAULT NULL COMMENT '事件摘要(给人看)',
  payload     mediumtext COMMENT '原始报文',
  result      varchar(20) NOT NULL DEFAULT 'RECEIVED' COMMENT 'RECEIVED/PROCESSED/IGNORED/FAILED',
  message     varchar(500) DEFAULT NULL COMMENT '处理说明',
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (event_id),
  KEY idx_wh_proj (project_id),
  KEY idx_wh_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='外部事件(Webhook)接收留痕';

-- 5. 编码阶段准出：MR 必须评审过（没有 MR 记录就是"未接入"，不算通过）
INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'mr_reviewed', '合并请求均已评审通过', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'CODING';

-- 6. 部署阶段准出：环境要先有，部署要有记录
INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'env_ready', '部署环境已登记', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DEPLOY';

INSERT IGNORE INTO rdm_gate_check (gate_id, check_key, check_name, required)
SELECT g.gate_id, 'deploy_done', '已有成功的部署记录', 1
FROM rdm_gate g JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE g.gate_type = 'EXIT' AND s.stage_code = 'DEPLOY';

-- 7. 权限点
INSERT IGNORE INTO aoa_permission (permission_code, permission_name, module, description)
VALUES ('rdm:mr:read', '合并请求-查看', 'rdm', '研发项目-合并请求-查看'),
       ('rdm:mr:write', '合并请求-编辑', 'rdm', '研发项目-合并请求-编辑'),
       ('rdm:deploy:read', '部署运维-查看', 'rdm', '研发项目-部署运维-查看'),
       ('rdm:deploy:write', '部署运维-编辑', 'rdm', '研发项目-部署运维-编辑');

-- 8. 菜单：合并请求 / 部署运维（挂在「研发项目管理」73 下，排在设计文档之后）
SET @exist_mr = (SELECT COUNT(*) FROM aoa_sys_menu WHERE menu_url = '/rdm/mr');
UPDATE aoa_sys_menu SET sort_id = sort_id + 1 WHERE parent_id = 73 AND sort_id >= 17 AND @exist_mr = 0;
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '合并请求', 'Share', '/rdm/mr', 73, 17, 2, 'C', 'true', 'rdm:mr:read'
FROM DUAL WHERE @exist_mr = 0;

SET @exist_dp = (SELECT COUNT(*) FROM aoa_sys_menu WHERE menu_url = '/rdm/deploy');
UPDATE aoa_sys_menu SET sort_id = sort_id + 1 WHERE parent_id = 73 AND sort_id >= 18 AND @exist_dp = 0;
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '部署运维', 'Promotion', '/rdm/deploy', 73, 18, 2, 'C', 'true', 'rdm:deploy:read'
FROM DUAL WHERE @exist_dp = 0;

-- 9. 权限挂到已有研发角色（与需求读写权限保持一致）
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT rp.role_id, p.permission_id
FROM aoa_role_permission rp
JOIN aoa_permission src ON src.permission_id = rp.permission_id
JOIN aoa_permission p ON p.permission_code IN
     ('rdm:mr:read', 'rdm:mr:write', 'rdm:deploy:read', 'rdm:deploy:write')
WHERE src.permission_code = 'rdm:requirement:write';

-- ============================================================
-- 验证
-- ============================================================
SELECT s.stage_code, c.check_id, c.check_key, c.check_name, c.required
FROM rdm_gate_check c
JOIN rdm_gate g ON g.gate_id = c.gate_id
JOIN rdm_stage s ON s.stage_id = g.stage_id
WHERE s.stage_code IN ('CODING', 'DEPLOY') AND g.gate_type = 'EXIT'
ORDER BY s.stage_code, c.check_id;

SELECT menu_id, parent_id, menu_name, menu_url, sort_id FROM aoa_sys_menu
WHERE parent_id = 73 ORDER BY sort_id;

SELECT r.role_name, p.permission_code
FROM aoa_role_permission rp
JOIN aoa_role_ r ON r.role_id = rp.role_id
JOIN aoa_permission p ON p.permission_id = rp.permission_id
WHERE p.permission_code IN ('rdm:mr:read', 'rdm:mr:write', 'rdm:deploy:read', 'rdm:deploy:write')
ORDER BY r.role_id, p.permission_code;
