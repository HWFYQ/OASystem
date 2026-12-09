-- 权限测试管理：只授予系统管理员，用于核验数据库 RBAC 的实际生效结果。
INSERT INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
('system:permission:test', '权限测试管理', 'system', '查看并核验当前用户与角色的实际权限结果')
ON DUPLICATE KEY UPDATE
  `permission_name` = VALUES(`permission_name`),
  `module` = VALUES(`module`),
  `description` = VALUES(`description`);

INSERT INTO `aoa_sys_menu`
(`menu_id`, `menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`) VALUES
(43, '权限测试管理', 'Key', '/system/permission-test', 2, 11, 2, 'C', 'true', 'system:permission:test')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `menu_icon` = VALUES(`menu_icon`),
  `menu_url` = VALUES(`menu_url`),
  `parent_id` = VALUES(`parent_id`),
  `sort_id` = VALUES(`sort_id`),
  `menu_grade` = VALUES(`menu_grade`),
  `menu_type` = VALUES(`menu_type`),
  `is_show` = VALUES(`is_show`),
  `perm_code` = VALUES(`perm_code`);

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, `permission_id` FROM `aoa_permission` WHERE `permission_code` = 'system:permission:test';

UPDATE `aoa_role_`
SET `menu_ids` = JSON_ARRAY_APPEND(COALESCE(`menu_ids`, JSON_ARRAY()), '$', 43)
WHERE `role_id` = 1
  AND JSON_CONTAINS(COALESCE(`menu_ids`, JSON_ARRAY()), '43') = 0;
