-- =====================================================================
-- 摘除 6 个误配的"研发项目经理(15)"扩展角色：完成需求/缺陷按组归属的收口
-- 日期：2026-11-03
--
-- 依据（均已逐人核实）：
--   张三(2)/李四(3)/陈昊(18)/周琳(48)/杨光(49)/陆强(75) 均不在 rdm_project.manager_user_id，
--   也不是任何项目的 PROJECT_MANAGER 成员（杨光仅 CHIEF_ENGINEER、陆强仅 WORKER）。
--   挂 15 属于角色误配，会带出需求/缺陷/发布/部署/结项等 PM 菜单与权限码。
--
-- 操作：只置 aoa_user_role.is_active=0（保留记录，可随时恢复），不动主角色。
-- 幂等：重复执行无副作用。
-- =====================================================================

START TRANSACTION;

UPDATE aoa_user_role
SET is_active = 0
WHERE role_id = 15 AND user_id IN (2, 3, 18, 48, 49, 75);

COMMIT;

-- ---------------------------------------------------------------------
-- 回滚（如其中某人确需 PM 权限）：
-- UPDATE aoa_user_role SET is_active = 1 WHERE role_id = 15 AND user_id IN (2,3,18,48,49,75);
-- ---------------------------------------------------------------------

-- 验证：
-- SELECT ur.user_id, u.user_realname, ur.role_id, ur.is_active
--  FROM aoa_user_role ur JOIN aoa_user u ON u.user_id = ur.user_id
--  WHERE ur.role_id = 15 ORDER BY ur.user_id;
