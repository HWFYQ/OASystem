-- =============================================================
-- 智能表格 P4：自建表 + 表单视图 菜单
-- 2026-10-28
-- =============================================================
-- 挂在「研发管理」父菜单（parent_id = 73）下，与任务视图 / 计划体检同级。
-- 权限码复用已有的 sheet:view:manage（建表）与 sheet:record:write（填表单），
-- 研发中心总监 / 研发项目经理 / 产品需求主管 三个角色已具备，无需额外授权。
-- =============================================================

INSERT INTO aoa_sys_menu(menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '自建表', 'Grid', '/sheet/manage', 73, 25, 2, 'C', 1, 'sheet:view:manage' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_url = '/sheet/manage');

INSERT INTO aoa_sys_menu(menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '表单填写', 'Document', '/sheet/form', 73, 26, 2, 'C', 1, 'sheet:record:write' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_url = '/sheet/form');

SELECT menu_id, menu_name, menu_url, parent_id, sort_id, perm_code
FROM aoa_sys_menu WHERE menu_url IN ('/sheet/manage', '/sheet/form') ORDER BY sort_id;
