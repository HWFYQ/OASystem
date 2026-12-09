-- =====================================================================
-- 测试组（aoa_dept 22）侧边栏权限收口：去掉「版本发布 / 部署运维 / 运维闭环」
-- 日期：2026-11-03
--
-- 根因：侧边栏菜单 = 用户所有有效角色的 menu_ids 并集。
--   角色 15 研发项目经理 的 menu_ids 含 91(版本发布)、107(部署运维)、108(运维闭环)；
--   测试组内两人被误配为 15，于是即使岗位是测试，侧边栏也出现了发布与运维入口。
--
-- 事实核对（执行前已确认）：
--   刘洋(19)  aoa_user.role_id=3，aoa_user_role 额外挂 15，且无任何项目负责人/成员记录
--   秦朗(84)  aoa_user.role_id=15，无 user_role 记录，同样无项目负责人/成员记录
--   韩冰(76)、田宇(79) = 3 + 19，马晓东(72) = 19，林晓彤(93)、何雨欣(94) = 3
--     → 这几人的菜单并集本来就不含 91/107/108，无需处理
--
-- 改动范围：只改角色归属，不动 rdm_project / rdm_project_member / rdm_project_task
-- =====================================================================

START TRANSACTION;

-- 1) 秦朗：主角色 研发项目经理(15) → 质量测试工程师(19)
UPDATE aoa_user
   SET role_id = 19
 WHERE user_id = 84 AND role_id = 15;

-- 2) 刘洋：附加角色 15 → 19（保留其主角色 3 普通员工，uk_user_role 不会冲突）
UPDATE aoa_user_role
   SET role_id = 19
 WHERE user_id = 19 AND role_id = 15;

COMMIT;

-- ---------------------------------------------------------------------
-- 回滚（如需还原）：
-- UPDATE aoa_user SET role_id = 15 WHERE user_id = 84;
-- UPDATE aoa_user_role SET role_id = 15 WHERE user_id = 19 AND role_id = 19;
-- ---------------------------------------------------------------------

-- 验证：测试组 8 人的可见菜单并集，91 / 107 / 108 必须一条都查不到
-- SELECT u.user_id, u.user_realname,
--        GROUP_CONCAT(DISTINCT jt.menu_id ORDER BY jt.menu_id) AS menus,
--        SUM(jt.menu_id IN (91,107,108)) AS leak_cnt
--   FROM aoa_user u
--   JOIN (SELECT user_id, role_id FROM aoa_user
--         UNION
--         SELECT user_id, role_id FROM aoa_user_role
--          WHERE is_active = 1
--            AND (valid_from  IS NULL OR valid_from  <= CURDATE())
--            AND (valid_until IS NULL OR valid_until >= CURDATE())) ur ON ur.user_id = u.user_id
--   JOIN aoa_role_ r ON r.role_id = ur.role_id
--   JOIN JSON_TABLE(r.menu_ids, '$[*]' COLUMNS (menu_id BIGINT PATH '$')) jt
--  WHERE u.dept_id = 22
--  GROUP BY u.user_id, u.user_realname;
