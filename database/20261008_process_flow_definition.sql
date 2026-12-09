-- 审批引擎升级：可配置流程定义 + 多审批人任务 + 抄送 + 催办
-- 向后兼容：默认流程定义完全复刻原硬编码审批链，升级后行为不变

-- ============ 1. 流程定义 ============
CREATE TABLE IF NOT EXISTS `aoa_process_definition` (
  `def_id`       BIGINT       NOT NULL AUTO_INCREMENT,
  `process_type` VARCHAR(50)  NOT NULL COMMENT '流程类型 holiday/bursement/...',
  `def_name`     VARCHAR(100) NOT NULL COMMENT '流程名称',
  `version`      INT          DEFAULT 1,
  `status`       TINYINT      DEFAULT 1 COMMENT '1启用 0停用',
  `remark`       VARCHAR(255) DEFAULT NULL,
  `create_time`  DATETIME     DEFAULT NULL,
  `update_time`  DATETIME     DEFAULT NULL,
  PRIMARY KEY (`def_id`),
  UNIQUE KEY `uk_def_type` (`process_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='流程定义：一种业务类型一套审批链';

-- ============ 2. 流程节点 ============
CREATE TABLE IF NOT EXISTS `aoa_process_node` (
  `node_id`           BIGINT       NOT NULL AUTO_INCREMENT,
  `def_id`            BIGINT       NOT NULL,
  `node_code`         VARCHAR(50)  NOT NULL COMMENT '节点编码 MANAGER/HR/FINANCE/ADMIN/LEADER',
  `node_name`         VARCHAR(100) NOT NULL COMMENT '节点名称',
  `node_type`         VARCHAR(20)  DEFAULT 'APPROVE' COMMENT 'APPROVE审批 / CC抄送',
  `approver_strategy` VARCHAR(30)  NOT NULL COMMENT 'DEPT_MANAGER部门主管 / ROLE角色 / SPECIFIC指定人 / COMPANY_LEADER公司领导',
  `approver_role`     VARCHAR(50)  DEFAULT NULL COMMENT 'strategy=ROLE 时的角色码',
  `approver_user_ids` JSON         DEFAULT NULL COMMENT 'strategy=SPECIFIC 时的用户ID数组',
  `multi_mode`        VARCHAR(20)  DEFAULT 'SINGLE' COMMENT 'SINGLE单人 / ALL会签 / ANY或签 / SEQUENTIAL依次',
  `form_permission`   JSON         DEFAULT NULL COMMENT '节点级表单权限 {"field":"read|edit|hide"}',
  `timeout_hours`     INT          DEFAULT NULL COMMENT '超时小时数，为空表示不启用',
  `timeout_action`    VARCHAR(20)  DEFAULT NULL COMMENT '超时动作 PASS自动通过 / REJECT自动驳回 / TRANSFER_UP转上级',
  `allow_transfer`    TINYINT      DEFAULT 1 COMMENT '允许转办',
  `allow_add_sign`    TINYINT      DEFAULT 1 COMMENT '允许加签',
  `sort_order`        INT          DEFAULT 1 COMMENT '节点顺序',
  PRIMARY KEY (`node_id`),
  KEY `idx_node_def` (`def_id`),
  UNIQUE KEY `uk_node_def_code` (`def_id`, `node_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='流程节点定义';

-- ============ 3. 节点连线（条件分支）============
CREATE TABLE IF NOT EXISTS `aoa_process_node_link` (
  `link_id`          BIGINT      NOT NULL AUTO_INCREMENT,
  `def_id`           BIGINT      NOT NULL,
  `source_node_code` VARCHAR(50) NOT NULL,
  `target_node_code` VARCHAR(50) NOT NULL,
  `condition_expr`   VARCHAR(500) DEFAULT NULL COMMENT '条件表达式，如 total_money > 5000',
  `is_default`       TINYINT     DEFAULT 0 COMMENT '是否为默认分支（无条件兜底）',
  `sort_order`       INT         DEFAULT 1,
  PRIMARY KEY (`link_id`),
  KEY `idx_link_def` (`def_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='节点连线与条件分支';

-- ============ 4. 审批任务实例（支撑会签/或签/依次）============
CREATE TABLE IF NOT EXISTS `aoa_process_task` (
  `task_id`     BIGINT       NOT NULL AUTO_INCREMENT,
  `process_id`  BIGINT       NOT NULL,
  `node_code`   VARCHAR(50)  NOT NULL,
  `node_name`   VARCHAR(100) DEFAULT NULL,
  `assignee_id` BIGINT       NOT NULL COMMENT '审批人',
  `multi_mode`  VARCHAR(20)  DEFAULT 'SINGLE',
  `seq`         INT          DEFAULT 1 COMMENT 'SEQUENTIAL 依次审批时的执行顺序',
  `status`      VARCHAR(20)  DEFAULT 'PENDING' COMMENT 'PENDING待审 / PASSED通过 / REJECTED驳回 / TRANSFERRED已转办 / CANCELLED已作废',
  `result`      VARCHAR(20)  DEFAULT NULL,
  `advice`      VARCHAR(500) DEFAULT NULL COMMENT '审批意见',
  `is_add_sign` TINYINT      DEFAULT 0 COMMENT '是否为加签产生的任务',
  `added_by`    BIGINT       DEFAULT NULL COMMENT '加签发起人',
  `timeout_at`  DATETIME     DEFAULT NULL,
  `create_time` DATETIME     DEFAULT NULL,
  `finish_time` DATETIME     DEFAULT NULL,
  PRIMARY KEY (`task_id`),
  KEY `idx_task_proc` (`process_id`),
  KEY `idx_task_node` (`process_id`, `node_code`),
  KEY `idx_task_assignee` (`assignee_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='审批任务实例：一个节点一条或多条（会签/或签）';

-- ============ 5. 抄送实例 ============
CREATE TABLE IF NOT EXISTS `aoa_process_cc` (
  `cc_id`      BIGINT      NOT NULL AUTO_INCREMENT,
  `process_id` BIGINT      NOT NULL,
  `user_id`    BIGINT      NOT NULL,
  `node_code`  VARCHAR(50) DEFAULT NULL,
  `is_read`    TINYINT     DEFAULT 0,
  `read_time`  DATETIME    DEFAULT NULL,
  `create_time` DATETIME   DEFAULT NULL,
  PRIMARY KEY (`cc_id`),
  KEY `idx_cc_proc` (`process_id`),
  KEY `idx_cc_user` (`user_id`, `is_read`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='流程抄送实例';

-- ============ 6. 催办记录 ============
CREATE TABLE IF NOT EXISTS `aoa_process_urge` (
  `urge_id`      BIGINT      NOT NULL AUTO_INCREMENT,
  `process_id`   BIGINT      NOT NULL,
  `from_user_id` BIGINT      NOT NULL COMMENT '催办发起人',
  `to_user_id`   BIGINT      NOT NULL COMMENT '被催办的审批人',
  `content`      VARCHAR(500) DEFAULT NULL,
  `create_time`  DATETIME    DEFAULT NULL,
  PRIMARY KEY (`urge_id`),
  KEY `idx_urge_proc` (`process_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='审批催办记录';

-- ============ 7. 主表扩展字段（可重复执行）============
SET @db := DATABASE();

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process' AND COLUMN_NAME='def_id') = 0,
  'ALTER TABLE `aoa_process` ADD COLUMN `def_id` BIGINT DEFAULT NULL COMMENT ''流程定义ID'' AFTER `process_type`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process' AND COLUMN_NAME='current_node_code') = 0,
  'ALTER TABLE `aoa_process` ADD COLUMN `current_node_code` VARCHAR(50) DEFAULT NULL COMMENT ''当前节点编码'' AFTER `current_approver_stage`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process' AND COLUMN_NAME='urge_count') = 0,
  'ALTER TABLE `aoa_process` ADD COLUMN `urge_count` INT DEFAULT 0 COMMENT ''催办次数'' AFTER `current_node_code`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ==================================================================
-- 默认流程定义：完全复刻原硬编码审批链，保证升级后行为不变
-- 规则回顾：
--   单级：official_outgoing / official_incoming / work_report  → MANAGER
--   补卡：attendance_patch                                    → MANAGER → HR
--   报销：bursement                                           → MANAGER → FINANCE → LEADER
--   行政：meeting_room / office_supplies                      → MANAGER → ADMIN   → LEADER
--   其他：holiday / evection / overtime / regular / resign    → MANAGER → HR      → LEADER
-- ==================================================================

-- ---------- 定义 ----------
INSERT IGNORE INTO `aoa_process_definition` (`process_type`, `def_name`, `version`, `status`, `create_time`) VALUES
  ('holiday',           '请假申请',   1, 1, NOW()),
  ('bursement',         '报销申请',   1, 1, NOW()),
  ('evection',          '出差申请',   1, 1, NOW()),
  ('overtime',          '加班申请',   1, 1, NOW()),
  ('regular',           '转正申请',   1, 1, NOW()),
  ('resign',            '离职申请',   1, 1, NOW()),
  ('work_report',       '工作汇报',   1, 1, NOW()),
  ('meeting_room',      '会议室预定', 1, 1, NOW()),
  ('office_supplies',   '办公用品领用',1,1, NOW()),
  ('official_outgoing', '公文发文',   1, 1, NOW()),
  ('official_incoming', '公文收文',   1, 1, NOW()),
  ('attendance_patch',  '考勤补卡',   1, 1, NOW());

-- ---------- 节点：所有类型首节点均为部门经理 ----------
INSERT INTO `aoa_process_node` (`def_id`, `node_code`, `node_name`, `node_type`, `approver_strategy`, `multi_mode`, `allow_transfer`, `allow_add_sign`, `sort_order`)
SELECT d.`def_id`, 'MANAGER', '部门经理审批', 'APPROVE', 'DEPT_MANAGER', 'SINGLE', 1, 1, 1
FROM `aoa_process_definition` d
WHERE NOT EXISTS (SELECT 1 FROM `aoa_process_node` n WHERE n.`def_id` = d.`def_id` AND n.`node_code` = 'MANAGER');

-- ---------- 二级节点 ----------
-- HR：holiday / evection / overtime / regular / resign / attendance_patch
INSERT INTO `aoa_process_node` (`def_id`, `node_code`, `node_name`, `node_type`, `approver_strategy`, `approver_role`, `multi_mode`, `sort_order`)
SELECT d.`def_id`, 'HR', '人事审批', 'APPROVE', 'ROLE', 'HR_SPECIALIST', 'SINGLE', 2
FROM `aoa_process_definition` d
WHERE d.`process_type` IN ('holiday','evection','overtime','regular','resign','attendance_patch')
  AND NOT EXISTS (SELECT 1 FROM `aoa_process_node` n WHERE n.`def_id` = d.`def_id` AND n.`node_code` = 'HR');

-- FINANCE：bursement
INSERT INTO `aoa_process_node` (`def_id`, `node_code`, `node_name`, `node_type`, `approver_strategy`, `approver_role`, `multi_mode`, `sort_order`)
SELECT d.`def_id`, 'FINANCE', '财务审批', 'APPROVE', 'ROLE', 'FINANCE', 'SINGLE', 2
FROM `aoa_process_definition` d
WHERE d.`process_type` = 'bursement'
  AND NOT EXISTS (SELECT 1 FROM `aoa_process_node` n WHERE n.`def_id` = d.`def_id` AND n.`node_code` = 'FINANCE');

-- ADMIN：meeting_room / office_supplies
INSERT INTO `aoa_process_node` (`def_id`, `node_code`, `node_name`, `node_type`, `approver_strategy`, `approver_role`, `multi_mode`, `sort_order`)
SELECT d.`def_id`, 'ADMIN', '行政审批', 'APPROVE', 'ROLE', 'ADMIN_SPECIALIST', 'SINGLE', 2
FROM `aoa_process_definition` d
WHERE d.`process_type` IN ('meeting_room','office_supplies')
  AND NOT EXISTS (SELECT 1 FROM `aoa_process_node` n WHERE n.`def_id` = d.`def_id` AND n.`node_code` = 'ADMIN');

-- ---------- 三级节点 LEADER ----------
-- 注意：attendance_patch 到 HR 即结束，不进 LEADER
INSERT INTO `aoa_process_node` (`def_id`, `node_code`, `node_name`, `node_type`, `approver_strategy`, `multi_mode`, `sort_order`)
SELECT d.`def_id`, 'LEADER', '公司领导审批', 'APPROVE', 'COMPANY_LEADER', 'SINGLE', 3
FROM `aoa_process_definition` d
WHERE d.`process_type` IN ('holiday','bursement','evection','overtime','regular','resign','meeting_room','office_supplies')
  AND NOT EXISTS (SELECT 1 FROM `aoa_process_node` n WHERE n.`def_id` = d.`def_id` AND n.`node_code` = 'LEADER');

-- ---------- 连线（线性顺序）----------
-- 一级 → 二级
INSERT INTO `aoa_process_node_link` (`def_id`, `source_node_code`, `target_node_code`, `is_default`, `sort_order`)
SELECT d.`def_id`, 'MANAGER', n.`node_code`, 1, 1
FROM `aoa_process_definition` d
JOIN `aoa_process_node` n ON n.`def_id` = d.`def_id` AND n.`sort_order` = 2
WHERE d.`process_type` NOT IN ('official_outgoing','official_incoming','work_report')
  AND NOT EXISTS (SELECT 1 FROM `aoa_process_node_link` l
                  WHERE l.`def_id` = d.`def_id` AND l.`source_node_code` = 'MANAGER');

-- 二级 → 三级
INSERT INTO `aoa_process_node_link` (`def_id`, `source_node_code`, `target_node_code`, `is_default`, `sort_order`)
SELECT d.`def_id`, n2.`node_code`, n3.`node_code`, 1, 2
FROM `aoa_process_definition` d
JOIN `aoa_process_node` n2 ON n2.`def_id` = d.`def_id` AND n2.`sort_order` = 2
JOIN `aoa_process_node` n3 ON n3.`def_id` = d.`def_id` AND n3.`sort_order` = 3
WHERE NOT EXISTS (SELECT 1 FROM `aoa_process_node_link` l
                  WHERE l.`def_id` = d.`def_id` AND l.`source_node_code` = n2.`node_code`);

-- ============ 7.1 新增审批扩展动作权限点 ============
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
  ('process:transfer',  '转办流程', 'process', '当前审批人将任务转交他人处理'),
  ('process:add_sign',  '加签流程', 'process', '当前审批人临时增加本节点审批人'),
  ('process:urge',      '催办流程', 'process', '发起人催促当前审批人处理'),
  ('process:terminate', '终止流程', 'process', '管理员在任意节点终止流程');

-- 授予系统管理员（role_id=1）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, p.`permission_id` FROM `aoa_permission` p
WHERE p.`permission_code` IN ('process:transfer','process:add_sign','process:urge','process:terminate');

-- 部门经理 / 公司领导 / 各专员也需转办、加签、催办（终止仅管理员）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p
  ON p.`permission_code` IN ('process:transfer','process:add_sign','process:urge')
WHERE r.`role_code` IN ('DEPT_MANAGER','COMPANY_LEADER','HR_SPECIALIST','FINANCE','ADMIN_SPECIALIST');

-- ---------- 回写主表 def_id ----------
UPDATE `aoa_process` p
JOIN `aoa_process_definition` d ON d.`process_type` = p.`process_type`
SET p.`def_id` = d.`def_id`
WHERE p.`def_id` IS NULL;

-- ============ 7.2 流程定义管理权限点（仅系统管理员）============
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
  ('process:definition', '流程定义管理', 'process', '配置审批链的节点、连线与条件分支');

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, p.`permission_id` FROM `aoa_permission` p
WHERE p.`permission_code` = 'process:definition';

-- ============ 7.3 审批链配置菜单 ============
-- menu_id=57：库中 aoa_sys_menu 最大已到 56，45 已被「办公用品类别」占用，勿改回小值。
-- 挂在「系统管理」(menu_id=2) 下：管理员授权的二级菜单（44人员管理/54组织管理/55系统配置/56审计安全）
-- 均为 parent_id=2，挂在这里与现有结构一致；挂「流程中心」(menu_id=4) 管理员看不到。
INSERT IGNORE INTO `aoa_sys_menu`
  (`menu_id`, `menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`)
VALUES
  (57, '审批链配置', 'Connection', '/process/definition', 2, 12, 2, 'C', 'true', 'process:definition');

-- 授予系统管理员（role_id=1）可见。
-- 用追加而非整体覆盖：库中 menu_ids 为实际值（如 [38,44,11,35,36,54,12,13,14,55,40,39,42,56,41,43,52,53]），
-- 硬编码覆盖会把其他菜单改丢；写成幂等追加，重复执行安全。
UPDATE `aoa_role_`
SET `menu_ids` = CONCAT(LEFT(`menu_ids`, LENGTH(`menu_ids`) - 1), ',57]')
WHERE `role_id` = 1
  AND `menu_ids` LIKE '[%]'
  AND `menu_ids` NOT LIKE '%57%';

-- ==================================================================
-- 历史在途流程迁移：补建审批任务，保证升级后仍可正常审批
-- 仅处理未完成流程（status_key 1待审批 / 2审批中 / 3待终审）
-- ==================================================================

-- 补当前节点编码
UPDATE `aoa_process`
SET `current_node_code` = `current_approver_stage`
WHERE `current_node_code` IS NULL AND `current_approver_stage` IS NOT NULL;

-- 补建待审任务
INSERT INTO `aoa_process_task`
  (`process_id`, `node_code`, `node_name`, `assignee_id`, `multi_mode`, `seq`, `status`, `create_time`)
SELECT p.`process_id`,
       COALESCE(p.`current_node_code`, p.`current_approver_stage`, 'MANAGER'),
       COALESCE(p.`current_node_code`, p.`current_approver_stage`, 'MANAGER'),
       p.`current_approver_id`,
       'SINGLE', 1, 'PENDING', COALESCE(p.`apply_time`, NOW())
FROM `aoa_process` p
WHERE p.`status_key` IN (1, 2, 3)
  AND p.`current_approver_id` IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM `aoa_process_task` t WHERE t.`process_id` = p.`process_id`);
