-- ============================================================================
-- 管理员隐藏「项目任务」菜单 (20261027)
--
-- 背景：20261018_project_task_board.sql 的授权脚本把「项目任务」菜单追加给了
--   所有含 任务管理(5)/发布任务(20)/接收任务(21) 菜单的角色，管理员被顺带加上；
--   但 20261021_role_permission_reassign.sql 的设计原则是
--   「系统管理员只管系统本身，不碰业务数据」，未给管理员任何 rdm:% 权限，
--   导致管理员点开菜单即报「权限不足： rdm:project:read」。
--
-- 修法：按既有原则，从系统管理员(role_id = 1)的 menu_ids 中移除该菜单，
--   而不是给管理员补 rdm 权限。
-- 幂等：可重复执行；菜单不存在或管理员本就没有该菜单时不动任何数据。
-- ============================================================================

SET @mid = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/task/project-tasks' LIMIT 1);

-- menu_ids 是 JSON 数字数组；MySQL 8 没有「按值删除」的函数，用 JSON_TABLE 重建
UPDATE aoa_role_ r
SET r.menu_ids = (
  SELECT COALESCE(JSON_ARRAYAGG(m.menu_id), JSON_ARRAY())
  FROM JSON_TABLE(COALESCE(r.menu_ids, JSON_ARRAY()), '$[*]'
       COLUMNS (menu_id BIGINT PATH '$')) m
  WHERE @mid IS NULL OR m.menu_id <> @mid
)
WHERE r.role_id = 1
  AND @mid IS NOT NULL
  AND JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@mid AS CHAR));

-- 验证：应返回 0 行
-- SELECT role_id, role_name FROM aoa_role_
--  WHERE role_id = 1 AND JSON_CONTAINS(COALESCE(menu_ids, JSON_ARRAY()),
--        CAST((SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/task/project-tasks' LIMIT 1) AS CHAR));
