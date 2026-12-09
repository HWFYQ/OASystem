-- =====================================================================
-- 缺陷闭环权分离：缺陷归测试，需求归产品（需求侧无需改动，现状已符合）
-- 日期：2026-11-03
--
-- 口径：
--   rdm:bug:write（登记/指派/标记修复/拒绝/编辑/删除）→ 19 测试 + 14/15 管理 + 3 开发(新增)
--   rdm:bug:close（置 VERIFIED 已验证 / CLOSED 已关闭）   → 19 测试主责 + 14 研发经理兜底 + 1 管理员
--   rdm:requirement:write → 维持 14/15/16（产品主管主导，现状即目标态，不动）
--
-- 配套代码：RdmDevController.updateBug 在 status=VERIFIED/CLOSED 时额外要求 rdm:bug:close。
-- 背景：此前"处理缺陷"与"关闭缺陷"共用 rdm:bug:write，开发(角色3)补 write 后就能自己关单，
--       与"缺陷归测试"冲突；拆码后开发只能走到 FIXED（已修复待验证）。
--
-- 说明：PermissionGuard 对系统管理员无特判（同样查 aoa_role_permission），故 close 必须显式授给 1。
--       项目经理 15 不授 close——按"缺陷归测试"口径，如需 PM 兜底再补一行。
-- =====================================================================

START TRANSACTION;

-- 1) 新增权限点（幂等）
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:bug:close', '缺陷验证关闭', 'rdm', '置为已验证/已关闭：测试组的缺陷闭环权'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:bug:close');

SET @close_id = (SELECT permission_id FROM aoa_permission WHERE permission_code = 'rdm:bug:close');
SET @write_id = (SELECT permission_id FROM aoa_permission WHERE permission_code = 'rdm:bug:write');

-- 2) rdm:bug:close → 系统管理员(1) / 研发中心总监(14) / 质量测试工程师(19)
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id) VALUES
 (1, @close_id), (14, @close_id), (19, @close_id);

-- 3) rdm:bug:write → 普通员工(3)：开发可登记缺陷、标记修复(FIXED)，但关不了单
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id) VALUES
 (3, @write_id);

COMMIT;

-- ---------------------------------------------------------------------
-- 回滚：
-- DELETE rp FROM aoa_role_permission rp JOIN aoa_permission p ON p.permission_id = rp.permission_id
--  WHERE (p.permission_code = 'rdm:bug:close' AND rp.role_id IN (1,14,19))
--     OR (p.permission_code = 'rdm:bug:write' AND rp.role_id = 3);
-- UPDATE aoa_role_ SET ... （本脚本不涉及 menu_ids）
-- ---------------------------------------------------------------------

-- 验证：
-- SELECT rp.role_id, r.role_name, p.permission_code FROM aoa_role_permission rp
--  JOIN aoa_permission p ON p.permission_id = rp.permission_id JOIN aoa_role_ r ON r.role_id = rp.role_id
--  WHERE p.permission_code LIKE 'rdm:bug%' ORDER BY p.permission_code, rp.role_id;
