-- ============================================================
-- 数据大屏角色化拆分：为「个人工作台版」开放入口（幂等，可重复执行）
--
-- 背景：
--   大屏按 aoa_role_.data_scope 拆成三套视图
--     ALL        → ORG  全公司运营版（另含系统治理屏）
--     DEPT_TREE  → DEPT 本部门运营版
--     SELF       → SELF 个人工作台版
--   此前 screen:view 只授权给 1/2/4/6/7/8，普通员工(3)、实习生(5) 进不去大屏，
--   而这两类角色正是个人工作台版的使用者，必须补授权。
--
-- 配套后端改动（oa-cloud-screen）：
--   新增 support/ScreenScope、support/ScreenScopeResolver（角色 → 视图）
--   新增 service/impl/ScreenOrgLoader（组织/部门版）
--   新增 service/impl/ScreenPersonalLoader（个人版）
--   新增 service/impl/ScreenGovernanceLoader（系统治理屏）
--   新增接口 GET /api/screen/profile、GET /api/screen/governance
--   其余接口改为按 userId 取数，缓存 key 带上「视图+用户」避免串号
--
-- 执行方式（Windows）：
--   "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -uroot -p123456 \
--     --default-character-set=utf8mb4 -D oasys -e "source d:/Java/Javacode/OASystem/database/20261009_screen_role_scope.sql"
-- ============================================================

SET NAMES utf8mb4;

-- ============================================================
-- 1) 给普通员工(3)、实习生(5) 授权「数据大屏查看」
-- ============================================================
INSERT INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
         JOIN `aoa_permission` p ON p.`permission_code` = 'screen:view'
WHERE r.`role_id` IN (3, 5)
  AND NOT EXISTS (SELECT 1
                  FROM `aoa_role_permission` rp
                  WHERE rp.`role_id` = r.`role_id`
                    AND rp.`permission_id` = p.`permission_id`);

-- ============================================================
-- 2) 把「数据大屏」菜单(menu_id=66) 加进这两个角色的 menu_ids
--    侧边栏菜单由角色 menu_ids 下发，不补的话有权限也看不到入口
-- ============================================================
UPDATE `aoa_role_`
SET `menu_ids` = CASE
                     WHEN `menu_ids` IS NULL OR JSON_TYPE(`menu_ids`) <> 'ARRAY' THEN JSON_ARRAY(66)
                     ELSE JSON_ARRAY_APPEND(`menu_ids`, '$', 66)
    END
WHERE `role_id` IN (3, 5)
  AND (`menu_ids` IS NULL
    OR JSON_TYPE(`menu_ids`) <> 'ARRAY'
    OR NOT JSON_CONTAINS(`menu_ids`, '66'));

-- ============================================================
-- 验证
-- ============================================================
SELECT p.permission_code, r.role_id, r.role_name, r.role_code, r.data_scope
FROM `aoa_role_permission` rp
         JOIN `aoa_role_` r ON r.`role_id` = rp.`role_id`
         JOIN `aoa_permission` p ON p.`permission_id` = rp.`permission_id`
WHERE p.`permission_code` = 'screen:view'
ORDER BY r.`role_id`;

SELECT role_id, role_name, menu_ids
FROM `aoa_role_`
WHERE role_id IN (3, 5);
