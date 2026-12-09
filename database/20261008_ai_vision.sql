-- ============================================================
-- AI 图像识别（视觉/OCR）第 2 期
-- DeepSeek 不支持图片输入，视觉能力单独配一家模型（智谱 GLM-OCR 等）
-- 对话/工具调用仍由 DeepSeek 承担，两者并存互不影响
-- 幂等写法，可重复执行
-- ============================================================

-- ============ 1. 视觉模型配置项 ============
INSERT INTO `aoa_system_setting`
  (`setting_key`, `setting_value`, `setting_group`, `setting_name`, `remark`, `update_by`)
VALUES
  ('ai.vision.enabled', 'true',  'AI', '启用AI图像识别',   '关闭后图片识别接口不可用', 1),
  ('ai.vision.baseUrl', 'https://open.bigmodel.cn/api/paas/v4', 'AI', '视觉模型接口地址', 'OpenAI 兼容的 Chat Completions 根地址', 1),
  ('ai.vision.model',   'glm-ocr', 'AI', '视觉模型名称',   '如 glm-ocr / glm-4.6v-flash（免费档）', 1),
  ('ai.vision.apiKey',  '',       'AI', '视觉模型API Key', '服务端调用凭证，接口仅返回脱敏状态', 1),
  ('ai.vision.maxImageMb', '5',   'AI', '单张图片大小上限', '超过该大小的图片将被拒绝，单位 MB', 1)
ON DUPLICATE KEY UPDATE
  `setting_group` = VALUES(`setting_group`),
  `setting_name`  = VALUES(`setting_name`),
  `remark`        = VALUES(`remark`);

-- ============ 2. 权限点 ============
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
  ('ai:vision:recognize', 'AI图像识别', 'ai', '上传图片由视觉模型识别文字与结构化信息');

-- 授权给与 ai:chat 相同的角色
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p ON p.`permission_code` = 'ai:vision:recognize'
WHERE r.`role_id` IN (SELECT ur.`role_id` FROM `aoa_role_permission` ur
                      JOIN `aoa_permission` up ON up.`permission_id` = ur.`permission_id`
                      WHERE up.`permission_code` = 'ai:chat');

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, p.`permission_id` FROM `aoa_permission` p
WHERE p.`permission_code` = 'ai:vision:recognize';

-- ============ 3. 菜单 ============
-- menu_id=60，挂在「AI智能助手」(menu_id=37) 下，排在 AI智能体(59) 之后
INSERT IGNORE INTO `aoa_sys_menu`
  (`menu_id`, `menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`)
VALUES
  (60, 'AI图像识别', 'Picture', '/ai/ocr', 37, 4, 2, 'C', 'true', 'ai:vision:recognize');

UPDATE `aoa_role_`
SET `menu_ids` = CONCAT(LEFT(`menu_ids`, LENGTH(`menu_ids`) - 1), ',60]')
WHERE `role_id` = 1
  AND `menu_ids` LIKE '[%]'
  AND `menu_ids` NOT LIKE '%60%';
