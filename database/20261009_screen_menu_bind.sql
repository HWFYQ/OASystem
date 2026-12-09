-- 第 3 期 · 数据大屏：把大屏菜单挂到角色
-- 背景：菜单 aoa_sys_menu.menu_id=66（数据大屏 / screen）已存在，但此前没有写进任何角色的 menu_ids，
--       导致侧边栏看不到入口（权限点 screen:view 本身已经授权给了 6 个角色）。

SET @screen_menu_id = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url` = 'screen' LIMIT 1);

-- 拥有 screen:view 权限的角色都能在侧边栏看到「数据大屏」
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', @screen_menu_id)
WHERE r.role_id IN (
  SELECT rp.role_id
  FROM `aoa_role_permission` rp
  JOIN `aoa_permission` p ON p.permission_id = rp.permission_id
  WHERE p.permission_code = 'screen:view'
)
  AND @screen_menu_id IS NOT NULL
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@screen_menu_id AS JSON), '$');

-- 校验：应返回 6 行（SYS_ADMIN / DEPT_MANAGER / HR_SPECIALIST / FINANCE / COMPANY_LEADER / ADMIN_SPECIALIST）
SELECT r.role_code, r.role_name, JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@screen_menu_id AS JSON), '$') AS has_screen_menu
FROM `aoa_role_` r
WHERE r.role_id IN (
  SELECT rp.role_id
  FROM `aoa_role_permission` rp
  JOIN `aoa_permission` p ON p.permission_id = rp.permission_id
  WHERE p.permission_code = 'screen:view'
);
