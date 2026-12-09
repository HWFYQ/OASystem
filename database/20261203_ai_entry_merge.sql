-- ============================================================
-- AI 能力入口归位（2026-12-03）
--
-- 工作周报 / 全站搜索 / 异常扫描 不再作为独立页面，已分别并入：
--   工作周报  -> 首页 /dashboard 的「待办任务」面板 Tab
--   全站搜索  -> 顶栏全局搜索框
--   异常扫描  -> 通知中心「异常」Tab
--
-- 本脚本只清理菜单与角色菜单引用，保留权限点：
--   ai:summary:weekly、ai:chat 仍被接口和前端入口校验使用，不能删。
-- 全部语句幂等，可重复执行。
-- ============================================================

-- ---------- 1. 记录待清理的旧菜单编号 ----------
SET @weekly_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/weekly');
SET @search_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/search');
SET @anomaly_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/anomalies');

-- ---------- 2. 从角色 menu_ids 中移除这三个编号 ----------
UPDATE `aoa_role_` r
SET `menu_ids` = (
    SELECT COALESCE(JSON_ARRAYAGG(t.`id`), JSON_ARRAY())
    FROM (
        SELECT jt.`id` AS `id`
        FROM JSON_TABLE(r.`menu_ids`, '$[*]' COLUMNS (`id` BIGINT PATH '$')) jt
        WHERE jt.`id` NOT IN (COALESCE(@weekly_menu_id, 0), COALESCE(@search_menu_id, 0), COALESCE(@anomaly_menu_id, 0))
    ) t
)
WHERE JSON_VALID(r.`menu_ids`)
  AND (
    JSON_CONTAINS(r.`menu_ids`, CAST(@weekly_menu_id AS JSON))
    OR JSON_CONTAINS(r.`menu_ids`, CAST(@search_menu_id AS JSON))
    OR JSON_CONTAINS(r.`menu_ids`, CAST(@anomaly_menu_id AS JSON))
  );

-- ---------- 3. 删除菜单 ----------
DELETE FROM `aoa_sys_menu` WHERE `menu_url` IN ('/ai/weekly', '/ai/search', '/ai/anomalies');

-- ---------- 4. 校验：三条应查不到，权限点应仍在 ----------
SELECT menu_id, menu_name, menu_url FROM aoa_sys_menu
WHERE menu_url IN ('/ai/weekly', '/ai/search', '/ai/anomalies');

SELECT permission_code, permission_name FROM aoa_permission
WHERE permission_code IN ('ai:summary:weekly', 'ai:chat');
