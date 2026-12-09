-- 员工组织结构：删除权限仅授予系统管理员和人事专员。
INSERT INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
('system:employee:delete', '删除员工档案', 'system', '删除未关联登录账号的员工档案')
ON DUPLICATE KEY UPDATE
  `permission_name` = VALUES(`permission_name`),
  `module` = VALUES(`module`),
  `description` = VALUES(`description`);

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT `role_id`, (SELECT `permission_id` FROM `aoa_permission` WHERE `permission_code` = 'system:employee:delete')
FROM `aoa_role_`
WHERE `role_id` IN (1, 4);
