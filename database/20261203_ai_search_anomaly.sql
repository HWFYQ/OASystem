-- ============================================================
-- AI 工作洞察补充入口（2026-12-03）
--
-- 本期新增两个独立页面入口：
--   6) 全站搜索  /ai/search     权限复用 ai:chat（与后端接口校验一致）
--   7) 异常扫描  /ai/anomalies  权限复用 ai:chat
--
-- 为什么不新建权限点：这两个接口在服务端就是用 ai:chat 校验的，
-- 页面挂同一个码，能保证「菜单看得见 = 接口调得通」，不会出现
-- 有菜单点进去报权限不足的情况。
--
-- 挂载位置：parent_id = 64（「AI办公」目录）。挂顶级会与「流程中心」
-- 「任务管理」并列，看起来不像 AI 功能；目录 64 下已有 AI 助手、
-- 制度问答等 5 个页面，新入口接在 sort 6 至 8。
--
-- 全部语句幂等，可重复执行
-- 注意：用 mysql --default-character-set=utf8mb4 执行，否则中文菜单名会乱码
-- ============================================================

-- ---------- 1. 菜单入口 ----------
DELETE FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/search';
INSERT INTO `aoa_sys_menu` (`menu_name`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`, `menu_icon`)
VALUES ('全站搜索', '/ai/search', 64, 7, 1, 'C', 'true', 'ai:chat', 'Search');

DELETE FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/anomalies';
INSERT INTO `aoa_sys_menu` (`menu_name`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`, `menu_icon`)
VALUES ('异常扫描', '/ai/anomalies', 64, 8, 1, 'C', 'true', 'ai:chat', 'Warning');

-- 周报入口由 20261202_ai_work_insight.sql 创建，此处统一归类与排序，便于单独重跑本脚本
UPDATE `aoa_sys_menu` SET `parent_id` = 64, `sort_id` = 6, `is_show` = 'true'
WHERE `menu_url` = '/ai/weekly';

UPDATE `aoa_sys_menu` SET `is_show` = 'true' WHERE `menu_url` IN ('/ai/search', '/ai/anomalies');

-- ---------- 2. 角色菜单授权 ----------
-- 菜单建好还不够：本系统侧边栏读的是 aoa_role_.menu_ids（JSON 数组），
-- 不把新菜单编号补进去，页面路由存在但用户永远看不到入口。
-- 菜单脚本会 DELETE+INSERT，menu_id 每次都会变，所以这里按 menu_url 动态取编号，
-- 同时清掉历史脚本写进去的旧编号（128/132/133），避免角色配置里堆无效 ID。
SET @weekly_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/weekly');
SET @search_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/search');
SET @anomaly_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/anomalies');

UPDATE `aoa_role_` r
SET `menu_ids` = (
    SELECT JSON_ARRAYAGG(t.`id`)
    FROM (
        SELECT jt.`id` AS `id`
        FROM JSON_TABLE(r.`menu_ids`, '$[*]' COLUMNS (`id` BIGINT PATH '$')) jt
        WHERE jt.`id` NOT IN (128, 132, 133, @weekly_menu_id, @search_menu_id, @anomaly_menu_id)
        UNION ALL SELECT @weekly_menu_id
        UNION ALL SELECT @search_menu_id
        UNION ALL SELECT @anomaly_menu_id
    ) t
)
WHERE JSON_VALID(r.`menu_ids`)
  AND JSON_CONTAINS(r.`menu_ids`, CAST(64 AS JSON));

-- 周报接口按 ai:summary:weekly 校验；有 AI办公入口的角色都要能调用
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p ON p.`permission_code` = 'ai:summary:weekly'
WHERE JSON_VALID(r.`menu_ids`) AND JSON_CONTAINS(r.`menu_ids`, CAST(64 AS JSON));

-- ---------- 3. 校验 ----------
SELECT menu_id, menu_name, menu_url, parent_id, sort_id, perm_code, is_show
FROM aoa_sys_menu WHERE menu_url IN ('/ai/weekly', '/ai/search', '/ai/anomalies')
ORDER BY sort_id;
