-- ============================================================
-- AI 智能体（Agent）第 2 期
-- 1) 新增 Agent 配置项
-- 2) 新增智能体权限点与菜单
-- 说明：幂等写法，可重复执行
-- ============================================================

-- ============ 1. Agent 配置项 ============
INSERT INTO `aoa_system_setting`
  (`setting_key`, `setting_value`, `setting_group`, `setting_name`, `remark`, `update_by`)
VALUES
  ('ai.agent.enabled', 'true', 'AI', '启用AI智能体',  '关闭后智能体任务不可执行', 1),
  ('ai.agent.maxSteps', '6',   'AI', '智能体最大步数', '单次目标最多循环多少步后强制收尾，防止死循环', 1)
ON DUPLICATE KEY UPDATE
  `setting_group` = VALUES(`setting_group`),
  `setting_name`  = VALUES(`setting_name`),
  `remark`        = VALUES(`remark`);

-- ============ 2. 智能体权限点 ============
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
  ('ai:agent:run', 'AI智能体执行', 'ai', '下达目标，由 AI 自主规划并调用工具完成');

-- 授权给与 ai:chat 相同的角色（2~8）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p ON p.`permission_code` = 'ai:agent:run'
WHERE r.`role_id` IN (SELECT ur.`role_id` FROM `aoa_role_permission` ur
                      JOIN `aoa_permission` up ON up.`permission_id` = ur.`permission_id`
                      WHERE up.`permission_code` = 'ai:chat');

-- 系统管理员（role_id=1）不在 ai:chat 授权范围内，单独补授
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, p.`permission_id` FROM `aoa_permission` p
WHERE p.`permission_code` = 'ai:agent:run';

-- ============ 3. 智能体菜单 ============
-- menu_id=59，挂在「AI智能助手」(menu_id=37) 下，排在 AI知识库(58) 之后
INSERT IGNORE INTO `aoa_sys_menu`
  (`menu_id`, `menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`)
VALUES
  (59, 'AI智能体', 'MagicStick', '/ai/agent', 37, 3, 2, 'C', 'true', 'ai:agent:run');

-- 授予系统管理员可见（幂等追加）
UPDATE `aoa_role_`
SET `menu_ids` = CONCAT(LEFT(`menu_ids`, LENGTH(`menu_ids`) - 1), ',59]')
WHERE `role_id` = 1
  AND `menu_ids` LIKE '[%]'
  AND `menu_ids` NOT LIKE '%59%';
