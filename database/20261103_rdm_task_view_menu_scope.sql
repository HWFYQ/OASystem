-- =====================================================================
-- 任务视图（/rdm/task-view，menu_id=111）菜单收口
-- 日期：2026-11-03
--
-- 口径：任务视图 = 管理视角的排期/人员负载表，只给
--       系统管理员(1) / 研发中心总监(14) / 研发项目经理(15)
--       其余角色（产品需求主管 16、质量测试工程师 19、普通员工 3 …）一律不给。
--
-- 配套代码：UserServiceImpl 已把 111 从 RDM_BASE_MENUS 移到
--          RDM_MANAGER_MENUS（仅 1/14/15 补全）；本条只清角色 menu_ids 残留。
--
-- ⚠ 写法约定：menu_ids 是「数字」数组，JSON_SEARCH 只匹配字符串值，对数字返回 NULL，
--   而 JSON_REMOVE(x, NULL) 会返回 NULL —— 用
--       JSON_REMOVE(menu_ids, JSON_UNQUOTE(JSON_SEARCH(...)))
--   会把整列清空（本次已踩坑，靠 binlog before-image 恢复）。
--   改数组内容一律用 JSON_TABLE 展开 + JSON_ARRAYAGG 重组，见下方模板。
-- =====================================================================

START TRANSACTION;

-- 16 产品需求主管：移除 111（若不存在则不动，脚本可重复执行）
UPDATE aoa_role_ r
   SET r.menu_ids = COALESCE((
         SELECT JSON_ARRAYAGG(t.mid)
           FROM JSON_TABLE(r.menu_ids, '$[*]' COLUMNS (mid BIGINT PATH '$')) t
          WHERE t.mid <> 111), '[]')
 WHERE r.role_id = 16
   AND JSON_CONTAINS(r.menu_ids, '111');

COMMIT;

-- ---------------------------------------------------------------------
-- 回滚（如需还原）：
-- UPDATE aoa_role_ r
--    SET r.menu_ids = (SELECT JSON_ARRAYAGG(t.mid)
--                        FROM JSON_TABLE(r.menu_ids,'$[*]' COLUMNS (mid BIGINT PATH '$')) t)
--  WHERE r.role_id = 16;  -- 再手工补回 111 见 20261103_rdm_role_menu_restore.sql
-- ---------------------------------------------------------------------

-- 验证：含 111 的应只剩 1 / 14 / 15
-- SELECT role_id, role_name FROM aoa_role_ WHERE JSON_CONTAINS(menu_ids, '111');
