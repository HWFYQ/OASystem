-- ============================================================
-- 将 5 个 AI 一级菜单收归到 "AI办公" 父菜单下
-- 背景：用户反馈 5 个 AI 入口直接铺在侧边栏太凌乱，要求集中展示。
-- ============================================================

-- 1. 插入 AI 办公父菜单（目录型菜单，点击默认进入 AI 智能助手）
INSERT INTO aoa_sys_menu (menu_name, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code, menu_icon)
VALUES ('AI办公', '/ai', NULL, 11, 1, 'M', 'true', 'ai:workspace', 'MagicStick');

SET @ai_parent = LAST_INSERT_ID();

-- 2. 把 5 个 AI 菜单挂到父菜单下，并重新排子菜单顺序
UPDATE aoa_sys_menu SET parent_id = @ai_parent, menu_grade = 2, sort_id = 1 WHERE menu_id = 37; -- AI智能助手
UPDATE aoa_sys_menu SET parent_id = @ai_parent, menu_grade = 2, sort_id = 2 WHERE menu_id = 58; -- 制度问答
UPDATE aoa_sys_menu SET parent_id = @ai_parent, menu_grade = 2, sort_id = 3 WHERE menu_id = 60; -- AI图像识别
UPDATE aoa_sys_menu SET parent_id = @ai_parent, menu_grade = 2, sort_id = 4 WHERE menu_id = 59; -- AI智能体
UPDATE aoa_sys_menu SET parent_id = @ai_parent, menu_grade = 2, sort_id = 5 WHERE menu_id = 62; -- AI审批助手

-- 3. 父菜单入口权限（避免某些前端校验要求 perm_code 必须存在）
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
VALUES ('ai:workspace', 'AI办公入口', 'ai', 'AI办公父菜单入口权限')
ON DUPLICATE KEY UPDATE permission_name = VALUES(permission_name),
                        module          = VALUES(module),
                        description     = VALUES(description);

SET @perm_id = (SELECT permission_id FROM aoa_permission WHERE permission_code = 'ai:workspace');

-- 4. 给所有角色授予父菜单权限
DELETE FROM aoa_role_permission WHERE permission_id = @perm_id;
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT role_id, @perm_id FROM aoa_role_;

-- 5. 给所有角色 menu_ids 追加父菜单 ID（已含子菜单 ID，保留即可）
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', @ai_parent)
WHERE NOT JSON_CONTAINS(menu_ids, CAST(@ai_parent AS JSON));

-- 校验
SELECT menu_id, menu_name, menu_url, parent_id, sort_id, menu_grade
FROM aoa_sys_menu
WHERE menu_id = @ai_parent OR parent_id = @ai_parent
ORDER BY parent_id, sort_id;

SELECT role_id, role_name,
       JSON_CONTAINS(menu_ids, CAST(@ai_parent AS JSON)) has_ai_parent
FROM aoa_role_
ORDER BY role_id;
