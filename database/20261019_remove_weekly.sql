-- =====================================================================
-- 移除「工时周报」功能入口（公司固定 6 点下班、不做项目人天核算）
-- 1) 删除菜单 87（/rdm/weekly）
-- 2) 从所有角色授权中移除 87
-- 说明：后端接口与 rdm_weekly_report 表保留，不销毁数据，需要时可加回菜单恢复
-- =====================================================================
USE oasys;

DELETE FROM aoa_sys_menu WHERE menu_id = 87;
DELETE FROM aoa_sys_menu WHERE menu_url LIKE '%weekly%';

UPDATE aoa_role_ SET menu_ids = REPLACE(menu_ids, ', 87', '') WHERE menu_ids LIKE '%87%';
UPDATE aoa_role_ SET menu_ids = REPLACE(menu_ids, '87, ', '') WHERE menu_ids LIKE '87,%';
