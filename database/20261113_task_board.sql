-- ============================================================================
-- 任务看板 (2026-11-13)
--   1) 菜单: 任务管理 -> 任务看板 /task/board（不新增一级导航）
--   2) 权限点: task:board
--   3) 授权: 已拥有任务管理相关菜单/权限的角色自动追加
-- 说明: 看板数据全部来自 aoa_task + aoa_rel，不新增业务表；
--       左侧任务树按「我的任务视图 + 任务类型字典」实时统计，无独立分组表。
-- 幂等: 可重复执行
-- ============================================================================

-- ------------------------------------------------- 1) 菜单
SET @mid = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/task/board' LIMIT 1);
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '任务看板', 'Grid', '/task/board', 5, 3, 2, 'C', 'true', 'task:board'
WHERE @mid IS NULL;
SET @mid = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/task/board' LIMIT 1);

-- 菜单可见性由 aoa_role_.menu_ids JSON 数字数组控制；
-- 给已拥有 任务管理(5)/发布任务(20)/接收任务(21) 任一菜单的角色追加
UPDATE aoa_role_ r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', CAST(@mid AS UNSIGNED))
WHERE (JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '5')
    OR JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '20')
    OR JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '21'))
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@mid AS CHAR));

-- ------------------------------------------------- 2) 权限点
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'task:board', '查看任务看板', 'task', '按状态分列查看任务看板，拖拽卡片调整任务状态'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'task:board');

-- ------------------------------------------------- 3) 权限授权
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT DISTINCT rp.role_id, (SELECT permission_id FROM aoa_permission WHERE permission_code = 'task:board' LIMIT 1)
FROM aoa_role_permission rp
WHERE rp.permission_id IN (
  SELECT permission_id FROM aoa_permission WHERE permission_code IN ('task:create', 'task:update:self')
);
