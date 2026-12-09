-- =====================================================================
-- 需求管理归产品组、缺陷管理归测试组：角色菜单数据收口
-- 日期：2026-11-03
--
-- 口径（与 UserServiceImpl.filterRdmMenus 的代码层一致）：
--   需求管理(88)：产品组(dept 19) + 角色 1/14/15/16
--     —— 代码层已把 88 移出 RDM_BASE_MENUS，改为按产品组/产品角色补全；
--        角色数据 14/15/16 本就持有，无需改动。
--   缺陷管理(89)：测试组(dept 22 / 角色 19) + 开发组(dept 20/21，修单) + 角色 1/14/15
--     —— 产品需求主管(16) 的 menu_ids 仍含 89，若不移除，
--        角色并集会把缺陷入口带回来，代码层收口形同虚设。
--
-- 注意：严禁用 JSON_REMOVE(menu_ids, JSON_SEARCH(...)) 删数字数组元素——
--       JSON_SEARCH 对数字返回 NULL，JSON_REMOVE(x, NULL) 会把整列清成 NULL。
--       统一用 JSON_TABLE 展开 + JSON_ARRAYAGG 重组（幂等、可重跑）。
-- =====================================================================

START TRANSACTION;

UPDATE aoa_role_ r
SET r.menu_ids = COALESCE((
    SELECT JSON_ARRAYAGG(t.mid)
    FROM JSON_TABLE(r.menu_ids, '$[*]' COLUMNS(mid BIGINT PATH '$')) t
    WHERE t.mid <> 89
), JSON_ARRAY())
WHERE r.role_id = 16;

COMMIT;

-- ---------------------------------------------------------------------
-- 回滚：
-- UPDATE aoa_role_ SET menu_ids = JSON_ARRAY(1,3,4,5,6,8,10,13,16,18,22,24,27,30,33,37,40,44,46,48,52,53,55,57,58,61,62,63,64,67,68,71,73,74,88,89,90,91,99,102,103,104,77,100,114)
--  WHERE role_id = 16;  -- 若执行后需恢复，请以 binlog/备份中的原值为准
-- ---------------------------------------------------------------------

-- 验证：
-- SELECT role_id, role_name, JSON_CONTAINS(menu_ids, '88') AS has_req, JSON_CONTAINS(menu_ids, '89') AS has_bug
--  FROM aoa_role_ WHERE role_id IN (14,15,16,19);
