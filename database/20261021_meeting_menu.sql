-- =====================================================================
-- 会议管理提为父菜单
--   会议管理（新，父，menu_id=104）
--     ├─ 会议信息 = 原「会议管理」页面（会议室信息，menu_id=46）
--     ├─ 线上参会（menu_id=71）
--     └─ 会议助手（menu_id=68，is_show=false，不显示）
-- 两个坑，都踩过：
--   1) 必须先给 46 改名，再建父菜单。否则判重条件撞上还叫「会议管理」的 46，
--      新菜单插不进去，@m_meeting 就会取到 46 自己，46 变成自己的父（自环）。
--   2) 角色的 menu_ids 必须补上新的父菜单 id，
--      否则父菜单被菜单过滤挡掉，子菜单会变成没人点的孤立一级菜单。
-- 幂等，可重复执行。
-- =====================================================================
USE oasys;

-- 1) 先把原「会议管理」改名，腾出名字给父菜单
UPDATE aoa_sys_menu SET menu_name = '会议信息' WHERE menu_id = 46;

-- 2) 新建父菜单「会议管理」，顶掉原会议管理在系统管理下的位置（sort_id=11）
--    图标不能再沿用 OfficeBuilding：研发项目管理用的就是它，两个一级菜单撞脸
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '会议管理', 'ChatDotSquare', '/meeting', 2, 11, 2, 'M', 'true', 'meeting'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu m WHERE m.menu_name = '会议管理' AND m.parent_id = 2);

SET @m_meeting = (SELECT menu_id FROM aoa_sys_menu WHERE menu_name = '会议管理' AND parent_id = 2 LIMIT 1);

-- 已经建过父菜单的库，靠这条把图标改过来
UPDATE aoa_sys_menu SET menu_icon = 'ChatDotSquare' WHERE menu_id = @m_meeting AND menu_icon <> 'ChatDotSquare';

-- 3) 会议信息：页面和路由都原样保留，只是换个位置、换个名字、换个图标
--    图标用 Location（会议室地点），不再用 OfficeBuilding——那个和研发项目管理撞脸
UPDATE aoa_sys_menu
SET menu_name = '会议信息', menu_icon = 'Location', parent_id = @m_meeting, sort_id = 1, menu_grade = 3
WHERE menu_id = 46;

-- 4) 线上参会挂进来
UPDATE aoa_sys_menu
SET parent_id = @m_meeting, sort_id = 2, menu_grade = 3
WHERE menu_id = 71;

-- 5) 隐藏的旧「会议助手」也归到会议目录下，不再留在系统管理下占位
UPDATE aoa_sys_menu
SET parent_id = @m_meeting, menu_grade = 3
WHERE menu_id = 68;

-- 6) 只要角色能看到其中任意一个会议菜单，就得能看到新父菜单
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', CAST(@m_meeting AS UNSIGNED))
WHERE (JSON_CONTAINS(menu_ids, '46') OR JSON_CONTAINS(menu_ids, '71') OR JSON_CONTAINS(menu_ids, '68'))
  AND NOT JSON_CONTAINS(menu_ids, CAST(@m_meeting AS CHAR));
