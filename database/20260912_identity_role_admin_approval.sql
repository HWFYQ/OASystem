-- 身份模型与行政审批迁移（MySQL 8.x，可重复执行）
-- 模型：一个核心角色 + 若干功能角色 + 一个岗位 + 一个用工类型。

SET @add_role_type = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_role_' AND COLUMN_NAME = 'role_type') = 0,
  'ALTER TABLE `aoa_role_` ADD COLUMN `role_type` VARCHAR(20) NOT NULL DEFAULT ''FUNCTIONAL'' COMMENT ''CORE/FUNCTIONAL/LEGACY'' AFTER `role_code`',
  'SELECT 1'
);
PREPARE add_role_type_stmt FROM @add_role_type;
EXECUTE add_role_type_stmt;
DEALLOCATE PREPARE add_role_type_stmt;

SET @add_leader_advice = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_process' AND COLUMN_NAME = 'leader_advice') = 0,
  'ALTER TABLE `aoa_process` ADD COLUMN `leader_advice` VARCHAR(255) DEFAULT NULL AFTER `personnel_advice`',
  'SELECT 1'
);
PREPARE add_leader_advice_stmt FROM @add_leader_advice;
EXECUTE add_leader_advice_stmt;
DEALLOCATE PREPARE add_leader_advice_stmt;

SET @add_admin_advice = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_process' AND COLUMN_NAME = 'admin_advice') = 0,
  'ALTER TABLE `aoa_process` ADD COLUMN `admin_advice` VARCHAR(255) DEFAULT NULL AFTER `financial_advice`',
  'SELECT 1'
);
PREPARE add_admin_advice_stmt FROM @add_admin_advice;
EXECUTE add_admin_advice_stmt;
DEALLOCATE PREPARE add_admin_advice_stmt;

-- 四类核心角色、三类功能角色，以及只为历史数据保留的实习生旧角色。
UPDATE `aoa_role_` SET `role_type` = 'CORE'
WHERE `role_code` IN ('SYS_ADMIN','SYSTEM_ADMIN','COMPANY_LEADER','DEPT_MANAGER','DEPARTMENT_MANAGER','EMPLOYEE');
UPDATE `aoa_role_` SET `role_type` = 'FUNCTIONAL'
WHERE `role_code` IN ('HR_SPECIALIST','FINANCE','ADMIN_SPECIALIST');
UPDATE `aoa_role_` SET `role_name` = '财务专员',
  `role_describe` = '费用与报销流程复核'
WHERE `role_code` = 'FINANCE';
UPDATE `aoa_role_` SET `role_type` = 'LEGACY',
  `role_name` = '实习生（兼容）',
  `role_describe` = '历史兼容角色；实际用工身份由 employment_type=INTERN 表示'
WHERE `role_code` = 'INTERN';

INSERT INTO `aoa_role_`
  (`role_name`,`role_code`,`role_type`,`role_value`,`create_time`,`role_describe`,`data_scope`,`menu_ids`)
VALUES
  ('行政专员','ADMIN_SPECIALIST','FUNCTIONAL',8,NOW(),'办公用品、会议室等行政类流程复核','ALL','[1,4,18,33,34,37]')
ON DUPLICATE KEY UPDATE
  `role_name` = VALUES(`role_name`), `role_type` = VALUES(`role_type`),
  `role_describe` = VALUES(`role_describe`), `data_scope` = VALUES(`data_scope`),
  `menu_ids` = VALUES(`menu_ids`);

-- 旧主角色先保留为附加功能角色，再把主角色统一为普通员工。
INSERT INTO `aoa_user_role`
  (`user_id`,`role_id`,`valid_from`,`valid_until`,`is_active`,`source`,`created_by`)
SELECT u.`user_id`, u.`role_id`, COALESCE(u.`valid_from`, CURRENT_DATE), u.`valid_until`, 1, 'IDENTITY_MODEL_MIGRATION', 1
FROM `aoa_user` u
JOIN `aoa_role_` r ON r.`role_id` = u.`role_id`
WHERE r.`role_type` = 'FUNCTIONAL'
ON DUPLICATE KEY UPDATE `is_active` = 1, `source` = 'IDENTITY_MODEL_MIGRATION';

SET @employee_role_id = (SELECT `role_id` FROM `aoa_role_` WHERE `role_code` = 'EMPLOYEE' LIMIT 1);
INSERT INTO `aoa_user_role`
  (`user_id`,`role_id`,`valid_from`,`valid_until`,`is_active`,`source`,`created_by`)
SELECT u.`user_id`, @employee_role_id, COALESCE(u.`valid_from`, CURRENT_DATE), u.`valid_until`, 1, 'IDENTITY_MODEL_MIGRATION', 1
FROM `aoa_user` u
JOIN `aoa_role_` r ON r.`role_id` = u.`role_id`
WHERE r.`role_type` IN ('FUNCTIONAL','LEGACY') OR u.`employment_type` = 'INTERN'
ON DUPLICATE KEY UPDATE `is_active` = 1, `source` = 'IDENTITY_MODEL_MIGRATION';

UPDATE `aoa_user` u
JOIN `aoa_role_` r ON r.`role_id` = u.`role_id`
SET u.`role_id` = @employee_role_id
WHERE r.`role_type` IN ('FUNCTIONAL','LEGACY');

-- 实习是用工类型，不再作为生效角色；功能审批职责也不授予实习人员。
UPDATE `aoa_user_role` ur
JOIN `aoa_user` u ON u.`user_id` = ur.`user_id`
JOIN `aoa_role_` r ON r.`role_id` = ur.`role_id`
SET ur.`is_active` = 0, ur.`source` = 'DISABLED_BY_EMPLOYMENT_POLICY'
WHERE u.`employment_type` = 'INTERN' AND r.`role_type` IN ('FUNCTIONAL','LEGACY');

-- 为行政组织提供标准部门和岗位；人员仍由管理员按真实员工资料维护。
INSERT INTO `aoa_dept`
  (`dept_name`,`parent_id`,`dept_floor`,`dept_tel`,`dept_email`,`manager_id`,`dept_create`,`dept_start`)
SELECT '行政部', 0, '五楼', '88886666', 'admin-office@company.com', NULL, NOW(), CURRENT_DATE
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dept` WHERE `dept_name` = '行政部');

INSERT INTO `aoa_position` (`name`,`level`,`describe`,`dept_id`,`create_time`)
SELECT '行政专员', 5, '负责办公用品、会议室等行政事务', d.`dept_id`, NOW()
FROM `aoa_dept` d
WHERE d.`dept_name` = '行政部'
  AND NOT EXISTS (SELECT 1 FROM `aoa_position` p WHERE p.`dept_id` = d.`dept_id` AND p.`name` = '行政专员');

-- 提供一个可登录、可实际承接行政复核节点的示例行政专员。
SET @admin_dept_id = (SELECT `dept_id` FROM `aoa_dept` WHERE `dept_name` = '行政部' LIMIT 1);
SET @admin_position_id = (SELECT `position_id` FROM `aoa_position`
  WHERE `dept_id` = @admin_dept_id AND `name` = '行政专员' LIMIT 1);
INSERT INTO `aoa_user`
  (`user_name`,`employee_no`,`password`,`user_realname`,`user_sex`,`role_id`,`dept_id`,`position_id`,
   `father_id`,`user_mobile`,`company_email`,`personal_mail`,`user_jointime`,`user_isoffice`,`registration_status`,
   `employment_type`,`account_status`,`valid_from`,`self_registered`)
SELECT 'xingzheng','ADM001','123456','周敏','女',@employee_role_id,@admin_dept_id,@admin_position_id,
       NULL,'13800000009','zhoumin@company.com',NULL,NOW(),1,1,'REGULAR','ACTIVE',CURRENT_DATE,0
WHERE NOT EXISTS (SELECT 1 FROM `aoa_user` WHERE `user_name` = 'xingzheng')
  AND NOT EXISTS (SELECT 1 FROM `aoa_user` WHERE `employee_no` = 'ADM001');

SET @admin_user_id = (SELECT `user_id` FROM `aoa_user` WHERE `user_name` = 'xingzheng' LIMIT 1);
INSERT INTO `aoa_employee`
  (`username`,`employee_no`,`real_name`,`gender`,`mobile`,`company_email`,`personal_mail`,`source`,`dept_id`,`position_id`,
   `hire_date`,`employment_type`,`employment_status`,`employment_start`,`status`,`submitted_by`,
   `submit_time`,`reviewed_by`,`review_time`,`review_remark`)
SELECT u.`user_name`,u.`employee_no`,u.`user_realname`,u.`user_sex`,u.`user_mobile`,u.`company_email`,u.`personal_mail`,
       'ACCOUNT_SYNC',u.`dept_id`,u.`position_id`,CURRENT_DATE,'REGULAR','ACTIVE',CURRENT_DATE,
       'APPROVED',1,NOW(),1,NOW(),'初始化行政专员账号'
FROM `aoa_user` u
WHERE u.`user_id` = @admin_user_id
  AND NOT EXISTS (SELECT 1 FROM `aoa_employee` e WHERE e.`username` = u.`user_name`);

INSERT INTO `aoa_user_role`
  (`user_id`,`role_id`,`valid_from`,`valid_until`,`is_active`,`source`,`created_by`)
SELECT @admin_user_id, r.`role_id`, CURRENT_DATE, NULL, 1, 'INITIAL_ACCOUNT', 1
FROM `aoa_role_` r
WHERE @admin_user_id IS NOT NULL AND r.`role_code` IN ('EMPLOYEE','ADMIN_SPECIALIST')
ON DUPLICATE KEY UPDATE `is_active` = 1, `valid_until` = NULL, `source` = 'INITIAL_ACCOUNT';

-- 岗位规则自动补充功能角色，不改变任何人的核心角色。
INSERT INTO `aoa_user_role`
  (`user_id`,`role_id`,`valid_from`,`valid_until`,`is_active`,`source`,`created_by`)
SELECT u.`user_id`, r.`role_id`, CURRENT_DATE, u.`valid_until`, 1, 'POSITION_RULE', 1
FROM `aoa_user` u
JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
JOIN `aoa_dept` d ON d.`dept_id` = u.`dept_id`
JOIN `aoa_role_` r ON r.`role_code` = 'FINANCE'
WHERE u.`employment_type` <> 'INTERN' AND d.`dept_name` = '财务部'
  AND p.`name` IN ('会计','会计专员','财务经理','财务审批人')
ON DUPLICATE KEY UPDATE `is_active` = 1, `source` = 'POSITION_RULE';

INSERT INTO `aoa_user_role`
  (`user_id`,`role_id`,`valid_from`,`valid_until`,`is_active`,`source`,`created_by`)
SELECT u.`user_id`, r.`role_id`, CURRENT_DATE, u.`valid_until`, 1, 'POSITION_RULE', 1
FROM `aoa_user` u
JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
JOIN `aoa_dept` d ON d.`dept_id` = u.`dept_id`
JOIN `aoa_role_` r ON r.`role_code` = 'HR_SPECIALIST'
WHERE u.`employment_type` <> 'INTERN' AND d.`dept_name` = '人事部'
  AND p.`name` IN ('人事专员','招聘专员','薪酬绩效专员','培训专员')
ON DUPLICATE KEY UPDATE `is_active` = 1, `source` = 'POSITION_RULE';

INSERT INTO `aoa_user_role`
  (`user_id`,`role_id`,`valid_from`,`valid_until`,`is_active`,`source`,`created_by`)
SELECT u.`user_id`, r.`role_id`, CURRENT_DATE, u.`valid_until`, 1, 'POSITION_RULE', 1
FROM `aoa_user` u
JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
LEFT JOIN `aoa_dept` d ON d.`dept_id` = u.`dept_id`
JOIN `aoa_role_` r ON r.`role_code` = 'ADMIN_SPECIALIST'
WHERE u.`employment_type` <> 'INTERN'
  AND (p.`name` IN ('行政专员','行政主管','行政经理') OR d.`dept_name` = '行政部')
ON DUPLICATE KEY UPDATE `is_active` = 1, `source` = 'POSITION_RULE';

INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p ON p.`permission_code` IN
  ('process:create','process:review','process:read:dept','process:withdraw',
   'task:update:self','file:share','ai:chat','ai:summarize','ai:draft')
WHERE r.`role_code` = 'ADMIN_SPECIALIST';

-- 已进入错误“人事复核”节点的行政流程，在存在可用行政专员时重新指派。
SET @admin_approver_id = (
  SELECT u.`user_id`
  FROM `aoa_user` u
  JOIN `aoa_user_role` ur ON ur.`user_id` = u.`user_id` AND ur.`is_active` = 1
  JOIN `aoa_role_` r ON r.`role_id` = ur.`role_id` AND r.`role_code` = 'ADMIN_SPECIALIST'
  WHERE u.`user_isoffice` = 1 AND u.`account_status` = 'ACTIVE'
    AND (ur.`valid_from` IS NULL OR ur.`valid_from` <= CURRENT_DATE)
    AND (ur.`valid_until` IS NULL OR ur.`valid_until` >= CURRENT_DATE)
  ORDER BY u.`user_id` LIMIT 1
);
UPDATE `aoa_process`
SET `current_approver_stage` = 'ADMIN', `current_approver_id` = @admin_approver_id
WHERE @admin_approver_id IS NOT NULL
  AND `process_type` IN ('office_supplies','meeting_room')
  AND `current_approver_stage` = 'HR'
  AND CAST(`status_key` AS UNSIGNED) NOT IN (4,5);
