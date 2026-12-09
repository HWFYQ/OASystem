-- =====================================================================
-- 研发管理视角菜单收口
-- 日期：2026-11-03
--
-- 口径：
--   研发看板(101) / 逾期台账(116) / 考核台账(117)  → 只给 研发中心总监(14) + 研发项目经理(15)
--                                                    （系统管理员 1 由代码层补全）
--   自动化运行日志(112)                            → 只给 系统管理员(1)
--
-- 配套代码：UserServiceImpl 已把 101/116/117 从 RDM_BASE_MENUS 移到
--          RDM_MANAGER_MENUS（仅 1/14/15 补全），112 从 isOps||isPm||isLeader 改为仅 1。
--
-- ⚠ 写法约定：menu_ids 是「数字」数组，严禁
--       JSON_REMOVE(menu_ids, JSON_UNQUOTE(JSON_SEARCH(menu_ids,'one','xxx')))
--   —— JSON_SEARCH 对数字返回 NULL，JSON_REMOVE(x, NULL) 会把整列置 NULL（本次已踩坑）。
--   统一用 JSON_TABLE 展开 + JSON_ARRAYAGG 重组，脚本可重复执行。
-- =====================================================================

START TRANSACTION;

-- 1) 研发看板(101)：收回 公司领导 / 运维 / 测试
UPDATE aoa_role_ r
   SET r.menu_ids = COALESCE((
         SELECT JSON_ARRAYAGG(t.mid)
           FROM JSON_TABLE(r.menu_ids, '$[*]' COLUMNS (mid BIGINT PATH '$')) t
          WHERE t.mid <> 101), '[]')
 WHERE r.role_id IN (7, 18, 19)
   AND JSON_CONTAINS(r.menu_ids, '101');

-- 2) 逾期台账(116)：收回 财务 / 公司领导 / 运维 / 测试
UPDATE aoa_role_ r
   SET r.menu_ids = COALESCE((
         SELECT JSON_ARRAYAGG(t.mid)
           FROM JSON_TABLE(r.menu_ids, '$[*]' COLUMNS (mid BIGINT PATH '$')) t
          WHERE t.mid <> 116), '[]')
 WHERE r.role_id IN (6, 7, 18, 19)
   AND JSON_CONTAINS(r.menu_ids, '116');

-- 3) 考核台账(117)：收回 财务 / 公司领导 / 运维 / 测试
UPDATE aoa_role_ r
   SET r.menu_ids = COALESCE((
         SELECT JSON_ARRAYAGG(t.mid)
           FROM JSON_TABLE(r.menu_ids, '$[*]' COLUMNS (mid BIGINT PATH '$')) t
          WHERE t.mid <> 117), '[]')
 WHERE r.role_id IN (6, 7, 18, 19)
   AND JSON_CONTAINS(r.menu_ids, '117');

-- 4) 自动化运行日志(112)：收回 研发中心总监，只保留系统管理员
UPDATE aoa_role_ r
   SET r.menu_ids = COALESCE((
         SELECT JSON_ARRAYAGG(t.mid)
           FROM JSON_TABLE(r.menu_ids, '$[*]' COLUMNS (mid BIGINT PATH '$')) t
          WHERE t.mid <> 112), '[]')
 WHERE r.role_id = 14
   AND JSON_CONTAINS(r.menu_ids, '112');

COMMIT;

-- 验证：101/116/117 只剩 14/15，112 只剩 1
-- SELECT 101 AS m, GROUP_CONCAT(role_name) FROM aoa_role_ WHERE JSON_CONTAINS(menu_ids,'101')
-- UNION ALL SELECT 112, GROUP_CONCAT(role_name) FROM aoa_role_ WHERE JSON_CONTAINS(menu_ids,'112')
-- UNION ALL SELECT 116, GROUP_CONCAT(role_name) FROM aoa_role_ WHERE JSON_CONTAINS(menu_ids,'116')
-- UNION ALL SELECT 117, GROUP_CONCAT(role_name) FROM aoa_role_ WHERE JSON_CONTAINS(menu_ids,'117');
