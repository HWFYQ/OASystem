-- Enterprise identity, RBAC/data scope, workflow approver and AI assistant.
-- Apply after oasys-mysql8.sql.

ALTER TABLE `aoa_user`
  ADD COLUMN `employment_type` VARCHAR(20) NOT NULL DEFAULT 'REGULAR' COMMENT 'INTERN/PROBATION/REGULAR/OUTSOURCED' AFTER `registration_status`,
  ADD COLUMN `account_status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'PENDING/ACTIVE/SUSPENDED/EXPIRED/DEPARTED' AFTER `employment_type`,
  ADD COLUMN `valid_from` DATE DEFAULT NULL AFTER `account_status`,
  ADD COLUMN `valid_until` DATE DEFAULT NULL AFTER `valid_from`,
  ADD COLUMN `mentor_id` BIGINT DEFAULT NULL AFTER `valid_until`,
  ADD KEY `idx_user_employment_type` (`employment_type`),
  ADD KEY `idx_user_account_status` (`account_status`),
  ADD KEY `idx_user_valid_until` (`valid_until`);

ALTER TABLE `aoa_employee`
  ADD COLUMN `employment_type` VARCHAR(20) NOT NULL DEFAULT 'REGULAR' COMMENT 'INTERN/PROBATION/REGULAR/OUTSOURCED' AFTER `hire_date`,
  ADD COLUMN `employment_status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT 'PRE_ENTRY/ACTIVE/CONVERTED/ENDED' AFTER `employment_type`,
  ADD COLUMN `employment_start` DATE DEFAULT NULL AFTER `employment_status`,
  ADD COLUMN `employment_end` DATE DEFAULT NULL AFTER `employment_start`,
  ADD COLUMN `mentor_id` BIGINT DEFAULT NULL AFTER `employment_end`,
  ADD KEY `idx_employee_employment` (`employment_type`, `employment_status`),
  ADD KEY `idx_employee_end` (`employment_end`);

ALTER TABLE `aoa_role_`
  ADD COLUMN `role_code` VARCHAR(80) DEFAULT NULL AFTER `role_name`,
  ADD COLUMN `data_scope` VARCHAR(20) NOT NULL DEFAULT 'SELF' COMMENT 'SELF/DEPT/DEPT_TREE/ALL' AFTER `role_describe`,
  ADD UNIQUE KEY `uk_role_code` (`role_code`);

UPDATE `aoa_role_` SET `role_code` = CASE `role_id`
  WHEN 1 THEN 'SUPER_ADMIN'
  WHEN 2 THEN 'DEPT_MANAGER'
  WHEN 3 THEN 'EMPLOYEE'
  WHEN 4 THEN 'HR_DIRECTOR'
  ELSE CONCAT('ROLE_', `role_id`) END
WHERE `role_code` IS NULL;

UPDATE `aoa_role_` SET `data_scope` = CASE `role_id`
  WHEN 1 THEN 'ALL'
  WHEN 2 THEN 'DEPT'
  WHEN 4 THEN 'ALL'
  ELSE 'SELF' END;

INSERT INTO `aoa_role_` (`role_id`, `role_name`, `role_code`, `role_value`, `create_time`, `role_describe`, `data_scope`, `menu_ids`)
VALUES (5, '实习生', 'INTERN', 5, NOW(), '限期、最小权限的实习人员角色', 'SELF',
        '[1,3,4,5,6,7,8,9,10,15,16,17,19,21,22,23,24,29,31,37]')
ON DUPLICATE KEY UPDATE `role_name` = VALUES(`role_name`), `data_scope` = VALUES(`data_scope`);

INSERT INTO `aoa_role_` (`role_id`, `role_name`, `role_code`, `role_value`, `create_time`, `role_describe`, `data_scope`, `menu_ids`)
VALUES (6, '财务审批人', 'FINANCE', 6, NOW(), '负责费用与报销流程审批', 'ALL',
        '[1,4,18,33,34,37]')
ON DUPLICATE KEY UPDATE `role_name` = VALUES(`role_name`), `data_scope` = VALUES(`data_scope`);

CREATE TABLE IF NOT EXISTS `aoa_user_role` (
  `user_role_id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `role_id` BIGINT NOT NULL,
  `valid_from` DATE DEFAULT NULL,
  `valid_until` DATE DEFAULT NULL,
  `is_active` TINYINT NOT NULL DEFAULT 1,
  `source` VARCHAR(30) NOT NULL DEFAULT 'MANUAL',
  `created_by` BIGINT DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_role_id`),
  UNIQUE KEY `uk_user_role` (`user_id`, `role_id`),
  KEY `idx_user_role_active` (`user_id`, `is_active`, `valid_until`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户多角色及有效期';

INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `valid_until`, `is_active`, `source`)
SELECT `user_id`, `role_id`, DATE(`user_jointime`), `valid_until`, 1, 'LEGACY_MIGRATION'
FROM `aoa_user`
WHERE `role_id` IS NOT NULL
ON DUPLICATE KEY UPDATE `is_active` = VALUES(`is_active`);

CREATE TABLE IF NOT EXISTS `aoa_permission` (
  `permission_id` BIGINT NOT NULL AUTO_INCREMENT,
  `permission_code` VARCHAR(100) NOT NULL,
  `permission_name` VARCHAR(100) NOT NULL,
  `module` VARCHAR(50) NOT NULL,
  `description` VARCHAR(255) DEFAULT NULL,
  PRIMARY KEY (`permission_id`),
  UNIQUE KEY `uk_permission_code` (`permission_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='操作权限点';

CREATE TABLE IF NOT EXISTS `aoa_role_permission` (
  `role_id` BIGINT NOT NULL,
  `permission_id` BIGINT NOT NULL,
  PRIMARY KEY (`role_id`, `permission_id`),
  KEY `idx_role_permission_permission` (`permission_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色操作权限';

INSERT INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
('system:user:read', '查看用户', 'system', '查看用户和组织信息'),
('system:user:write', '维护用户', 'system', '新增、修改、停用和删除用户'),
('system:role:manage', '管理角色权限', 'system', '维护角色、菜单和操作权限'),
('system:dept:manage', '管理部门', 'system', '新增、修改和删除组织部门'),
('system:employee:read', '查看员工档案', 'system', '查看员工档案列表'),
('system:employee:import', '导入员工档案', 'system', '批量导入待审核员工资料'),
('system:employee:review', '审核员工档案', 'system', '审核员工资料与注册账号'),
('process:create', '发起流程', 'process', '发起本人允许的业务流程'),
('process:review', '审批流程', 'process', '处理分配给本人的审批节点'),
('process:read:dept', '查看部门流程', 'process', '按数据范围查看部门流程'),
('task:create', '发布任务', 'task', '创建并分派任务'),
('task:update:self', '处理本人任务', 'task', '维护本人发布或接收的任务'),
('notice:publish', '发布通知公告', 'notice', '发布和维护通知公告'),
('file:share', '共享文件', 'file', '向用户或部门共享文件'),
('ai:chat', 'AI办公问答', 'ai', '使用AI办公问答'),
('ai:summarize', 'AI文本摘要', 'ai', '生成长文本摘要'),
('ai:draft', 'AI文稿生成', 'ai', '生成通知、邮件和工作汇报草稿'),
('ai:knowledge:department', 'AI部门知识', 'ai', '检索所在部门授权知识')
ON DUPLICATE KEY UPDATE `permission_name` = VALUES(`permission_name`), `description` = VALUES(`description`);

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, `permission_id` FROM `aoa_permission`;

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 2, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('process:create','process:review','process:read:dept','task:create','task:update:self',
                            'notice:publish','file:share','ai:chat','ai:summarize','ai:draft','ai:knowledge:department');

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 3, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('process:create','task:create','task:update:self','file:share','ai:chat','ai:summarize','ai:draft');

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 4, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('system:user:read','system:employee:read','system:employee:import','process:create','process:review',
                            'process:read:dept','task:create','task:update:self','notice:publish','file:share',
                            'ai:chat','ai:summarize','ai:draft','ai:knowledge:department');

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 5, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('process:create','task:update:self','ai:chat','ai:summarize');

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 6, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('process:create','process:review','process:read:dept','ai:chat','ai:summarize','ai:draft');

INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
VALUES (37, 'AI智能助手', 'MagicStick', '/ai/assistant', 0, 13, 1, 'C', 'true', 'ai:chat')
ON DUPLICATE KEY UPDATE `menu_name` = VALUES(`menu_name`), `menu_url` = VALUES(`menu_url`), `perm_code` = VALUES(`perm_code`);

UPDATE `aoa_role_`
SET `menu_ids` = JSON_ARRAY_APPEND(COALESCE(`menu_ids`, JSON_ARRAY()), '$', 37)
WHERE `role_id` IN (1,2,3,4) AND JSON_CONTAINS(COALESCE(`menu_ids`, JSON_ARRAY()), '37') = 0;

ALTER TABLE `aoa_process`
  ADD COLUMN `current_approver_id` BIGINT DEFAULT NULL AFTER `status_key`,
  ADD COLUMN `current_approver_stage` VARCHAR(30) DEFAULT NULL AFTER `current_approver_id`,
  ADD KEY `idx_process_approver` (`current_approver_id`, `status_key`);

CREATE TABLE IF NOT EXISTS `aoa_ai_conversation` (
  `conversation_id` BIGINT NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT NOT NULL,
  `title` VARCHAR(160) NOT NULL,
  `mode` VARCHAR(30) NOT NULL DEFAULT 'CHAT',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`conversation_id`),
  KEY `idx_ai_conversation_user` (`user_id`, `update_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI会话';

CREATE TABLE IF NOT EXISTS `aoa_ai_message` (
  `message_id` BIGINT NOT NULL AUTO_INCREMENT,
  `conversation_id` BIGINT NOT NULL,
  `user_id` BIGINT NOT NULL,
  `message_role` VARCHAR(20) NOT NULL,
  `content` MEDIUMTEXT NOT NULL,
  `model_name` VARCHAR(80) DEFAULT NULL,
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`message_id`),
  KEY `idx_ai_message_conversation` (`conversation_id`, `message_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI对话消息与审计记录';
