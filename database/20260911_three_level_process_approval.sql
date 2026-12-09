-- 三级审批运行配置：确保现有财务部会计可以处理报销的财务审批节点。
-- 角色以附加角色方式授予，不改变员工原有主角色。
SET @add_leader_advice = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
   WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_process' AND COLUMN_NAME = 'leader_advice') = 0,
  'ALTER TABLE `aoa_process` ADD COLUMN `leader_advice` VARCHAR(255) DEFAULT NULL AFTER `personnel_advice`',
  'SELECT 1'
);
PREPARE add_leader_advice_stmt FROM @add_leader_advice;
EXECUTE add_leader_advice_stmt;
DEALLOCATE PREPARE add_leader_advice_stmt;

INSERT INTO `aoa_user_role`
  (`user_id`, `role_id`, `valid_from`, `valid_until`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, r.`role_id`, CURRENT_DATE, NULL, 1, 'WORKFLOW_CONFIG', 1
FROM `aoa_user` u
JOIN `aoa_dept` d ON d.`dept_id` = u.`dept_id`
JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
JOIN `aoa_role_` r ON r.`role_code` = 'FINANCE'
WHERE d.`dept_name` = '财务部'
  AND p.`name` IN ('会计', '会计专员', '财务经理', '财务审批人')
  AND u.`user_isoffice` = 1
  AND u.`account_status` = 'ACTIVE'
ON DUPLICATE KEY UPDATE
  `is_active` = 1,
  `valid_until` = NULL,
  `source` = 'WORKFLOW_CONFIG';
