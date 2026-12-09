-- =====================================================================
-- 会议管理的授权范围：所有员工角色都能用，系统管理员不用
--   会议管理(104) → 会议信息(46) / 线上参会(71) / 会议助手(68，隐藏)
-- 菜单可见性由 aoa_role_.menu_ids 决定，父目录 id 必须一起给：
-- 只给子菜单不给父目录，子菜单会被当成没人点的孤立一级菜单。
-- 管理员前端另有 ADMIN_BLOCKED_PATHS 挡住会议页面，菜单里也就没必要再出现。
-- 幂等，可重复执行。
-- =====================================================================
USE oasys;

-- 1) 管理员剔除会议相关的 4 项
--    JSON_SEARCH 在数组里定位不到数字（返回 NULL），只能用 JSON_TABLE 拆出来重装
UPDATE aoa_role_
SET menu_ids = (SELECT JSON_ARRAYAGG(j.id)
                 FROM JSON_TABLE(menu_ids, '$[*]' COLUMNS (id BIGINT PATH '$')) j
                 WHERE j.id NOT IN (104, 46, 71, 68))
WHERE role_id = 1
  AND JSON_CONTAINS(menu_ids, '104');

-- 2) 其余角色一律补齐会议管理（父目录 + 两个入口 + 隐藏的会议助手）
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 104, '$', 46, '$', 71, '$', 68)
WHERE role_id <> 1
  AND NOT JSON_CONTAINS(menu_ids, '104');

-- 3) 已经有父目录但缺子项的补齐（商务经理/商务专员原本只配了线上参会）
UPDATE aoa_role_
SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 46, '$', 71)
WHERE role_id <> 1
  AND JSON_CONTAINS(menu_ids, '104')
  AND NOT JSON_CONTAINS(menu_ids, '46');
