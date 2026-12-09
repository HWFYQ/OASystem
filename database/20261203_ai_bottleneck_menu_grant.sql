-- ============================================================
-- 流程瓶颈分析入口与权限兜底（2026-12-03）
--
-- 问题：菜单表里已有 /process/bottleneck，但侧边栏读的是 aoa_role_.menu_ids，
-- 绝大多数角色没把该菜单编号配进去，所以页面入口看不到；AI 侧 analyzeProcessEfficiency
-- 又按 process:analysis:bottleneck 校验，角色没授权时会直接返回权限不足。
--
-- 处理：给能看到「流程中心」（menu_id=4）的角色补上菜单与权限点，全部幂等。
-- ============================================================

SET @bottleneck_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/process/bottleneck');

UPDATE `aoa_sys_menu`
SET `is_show` = 'true'
WHERE `menu_url` = '/process/bottleneck';

UPDATE `aoa_role_` r
SET `menu_ids` = (
    SELECT JSON_ARRAYAGG(t.`id`)
    FROM (
        SELECT jt.`id` AS `id`
        FROM JSON_TABLE(r.`menu_ids`, '$[*]' COLUMNS (`id` BIGINT PATH '$')) jt
        WHERE jt.`id` <> @bottleneck_menu_id
        UNION ALL SELECT @bottleneck_menu_id
    ) t
)
WHERE JSON_VALID(r.`menu_ids`)
  AND (JSON_CONTAINS(r.`menu_ids`, CAST(4 AS JSON)) OR r.`role_id` = 1)
  AND NOT JSON_CONTAINS(r.`menu_ids`, CAST(@bottleneck_menu_id AS JSON));

INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p ON p.`permission_code` = 'process:analysis:bottleneck'
WHERE JSON_VALID(r.`menu_ids`) AND JSON_CONTAINS(r.`menu_ids`, CAST(4 AS JSON));

SELECT `menu_id`, `menu_name`, `menu_url`, `parent_id`, `perm_code`
FROM `aoa_sys_menu` WHERE `menu_url` = '/process/bottleneck';

SELECT r.`role_id`, r.`role_name`
FROM `aoa_role_` r
JOIN `aoa_role_permission` rp ON rp.`role_id` = r.`role_id`
JOIN `aoa_permission` p ON p.`permission_id` = rp.`permission_id`
WHERE p.`permission_code` = 'process:analysis:bottleneck'
ORDER BY r.`role_id`;
