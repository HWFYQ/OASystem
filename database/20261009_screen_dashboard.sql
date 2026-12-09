-- ============================================================
-- 第 3 期 · 数据大屏：权限点 + 菜单 + 角色授权（幂等，可重复执行）
--
-- 配套改动：
--   后端：新增 oa-cloud-screen 微服务（端口 8092，context-path /screen）
--         接口 GET /api/screen/{overview,approval,attendance,ai,stream}
--   网关：新增路由 /api/screen/** → http://localhost:8092
--   前端：新增顶层路由 /screen（不套 Layout，全屏）+ views/screen/index.vue
--
-- 执行方式（Windows）：
--   "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -uroot -p123456 \
--     --default-character-set=utf8mb4 -D oasys -e "source d:/Java/Javacode/OASystem/database/20261009_screen_dashboard.sql"
-- ============================================================

SET NAMES utf8mb4;

-- ============================================================
-- 1) 权限点
--    说明：主键取 80（插入前 aoa_permission 最大为 79）
-- ============================================================
INSERT INTO `aoa_permission` (`permission_id`, `permission_code`, `permission_name`, `module`, `description`)
SELECT 80, 'screen:view', '数据大屏查看', 'screen', '查看数据大屏：运营总览 / 审批专项 / 考勤专项 / AI 使用监控'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_permission` WHERE `permission_code` = 'screen:view');

-- ============================================================
-- 2) 菜单：作为一级菜单（parent_id 为 NULL）
--    说明：主键取 66（插入前 aoa_sys_menu 最大为 65）
--    menu_url 存 'screen'，前端 router 将其归一到顶层路由 /screen
--    （router/index.js 的 menuAliases 里已加 '/screen/index' → '/screen'）
-- ============================================================
INSERT INTO `aoa_sys_menu`
    (`menu_id`, `menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`)
SELECT 66, '数据大屏', 'DataAnalysis', 'screen', NULL, 11, 1, 'C', 'true', 'screen:view'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url` = 'screen');

-- ============================================================
-- 3) 角色授权
--    开放给：系统管理员(1)、部门经理(2)、人事专员(4)、财务专员(6)、公司领导(7)、行政专员(8)
--    不开放给：普通员工(3)、实习生(5) —— 大屏呈现的是公司运营数据，不宜全员可见
-- ============================================================
INSERT INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
         JOIN `aoa_permission` p ON p.`permission_code` = 'screen:view'
WHERE r.`role_id` IN (1, 2, 4, 6, 7, 8)
  AND NOT EXISTS (SELECT 1
                  FROM `aoa_role_permission` rp
                  WHERE rp.`role_id` = r.`role_id`
                    AND rp.`permission_id` = p.`permission_id`);

-- ============================================================
-- 验证
-- ============================================================
SELECT menu_id, menu_name, menu_url, parent_id, sort_id, is_show, perm_code
FROM `aoa_sys_menu`
WHERE `menu_url` = 'screen';

SELECT p.permission_id, p.permission_code, p.permission_name, p.module
FROM `aoa_permission` p
WHERE p.`permission_code` = 'screen:view';

SELECT rp.role_id, r.role_name
FROM `aoa_role_permission` rp
         JOIN `aoa_permission` p ON p.`permission_id` = rp.`permission_id`
         JOIN `aoa_role_` r ON r.`role_id` = rp.`role_id`
WHERE p.`permission_code` = 'screen:view'
ORDER BY rp.`role_id`;
