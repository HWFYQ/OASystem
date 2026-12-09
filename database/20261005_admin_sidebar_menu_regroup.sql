-- 系统管理员侧边栏菜单重组（MySQL 8.x，可重复执行）
-- 目标结构（一级入口 7 个，最高二级）：
--   平台工作台                 sort 0
--   人员管理 > 用户管理/注册审批/员工信息   sort 1
--   组织管理 > 部门管理/角色权限/菜单管理   sort 2
--   系统配置 > 系统设置/考勤设置/AI配置    sort 3
--   审计安全 > 审计日志/权限测试管理       sort 4
--   跨部门协作                 sort 6
--   即时通讯                   sort 7（保持不变）
--
-- 同时撤销系统管理员的「会议室信息」菜单与权限（治理角色不参与办公资源业务）。

-- ---------------------------------------------------------------------------
-- 1. 新增三个分组目录（挂在「系统管理」menu_id=2 下，前端提升为一级入口）
-- ---------------------------------------------------------------------------
INSERT INTO `aoa_sys_menu` (`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT '组织管理','Grid','/system/org',2,2,2,'M','true','system:org'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url` = '/system/org');

INSERT INTO `aoa_sys_menu` (`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT '系统配置','Setting','/system/config',2,3,2,'M','true','system:config'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url` = '/system/config');

INSERT INTO `aoa_sys_menu` (`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT '审计安全','Lock','/system/security',2,4,2,'M','true','system:security'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url` = '/system/security');

SET @org_menu_id      = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/system/org'      LIMIT 1);
SET @config_menu_id   = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/system/config'   LIMIT 1);
SET @security_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = '/system/security' LIMIT 1);

-- ---------------------------------------------------------------------------
-- 2. 子菜单挂载到新目录并降为三级
-- ---------------------------------------------------------------------------
UPDATE `aoa_sys_menu`
SET `parent_id`  = @org_menu_id,
    `menu_grade` = 3,
    `sort_id`    = CASE `menu_id` WHEN 12 THEN 1 WHEN 13 THEN 2 WHEN 14 THEN 3 ELSE `sort_id` END
WHERE `menu_id` IN (12,13,14);   -- 部门管理 / 角色权限 / 菜单管理

UPDATE `aoa_sys_menu`
SET `parent_id`  = @config_menu_id,
    `menu_grade` = 3,
    `sort_id`    = CASE `menu_id` WHEN 40 THEN 1 WHEN 39 THEN 2 WHEN 42 THEN 3 ELSE `sort_id` END
WHERE `menu_id` IN (40,39,42);   -- 系统设置 / 考勤设置 / AI配置

UPDATE `aoa_sys_menu`
SET `parent_id`  = @security_menu_id,
    `menu_grade` = 3,
    `sort_id`    = CASE `menu_id` WHEN 41 THEN 1 WHEN 43 THEN 2 ELSE `sort_id` END
WHERE `menu_id` IN (41,43);      -- 审计日志 / 权限测试管理

-- ---------------------------------------------------------------------------
-- 3. 一级入口排序
-- ---------------------------------------------------------------------------
UPDATE `aoa_sys_menu` SET `sort_id` = 0 WHERE `menu_url` = '/system/home';          -- 平台工作台
UPDATE `aoa_sys_menu` SET `sort_id` = 1 WHERE `menu_url` = '/system/personnel';     -- 人员管理
UPDATE `aoa_sys_menu` SET `sort_id` = 6 WHERE `menu_url` = '/system/dept-collaboration'; -- 跨部门协作（排在即时通讯 7 之前）

-- ---------------------------------------------------------------------------
-- 4. 把新目录授权给已拥有其任一子菜单的角色（否则子菜单会被提升成散落的一级项）
-- ---------------------------------------------------------------------------
UPDATE `aoa_role_` r
SET r.`menu_ids` = JSON_ARRAY_APPEND(r.`menu_ids`, '$', @org_menu_id)
WHERE r.`menu_ids` IS NOT NULL AND JSON_VALID(r.`menu_ids`)
  AND (JSON_CONTAINS(r.`menu_ids`, '12', '$')
    OR JSON_CONTAINS(r.`menu_ids`, '13', '$')
    OR JSON_CONTAINS(r.`menu_ids`, '14', '$'))
  AND NOT JSON_CONTAINS(r.`menu_ids`, CAST(@org_menu_id AS CHAR), '$');

UPDATE `aoa_role_` r
SET r.`menu_ids` = JSON_ARRAY_APPEND(r.`menu_ids`, '$', @config_menu_id)
WHERE r.`menu_ids` IS NOT NULL AND JSON_VALID(r.`menu_ids`)
  AND (JSON_CONTAINS(r.`menu_ids`, '39', '$')
    OR JSON_CONTAINS(r.`menu_ids`, '40', '$')
    OR JSON_CONTAINS(r.`menu_ids`, '42', '$'))
  AND NOT JSON_CONTAINS(r.`menu_ids`, CAST(@config_menu_id AS CHAR), '$');

UPDATE `aoa_role_` r
SET r.`menu_ids` = JSON_ARRAY_APPEND(r.`menu_ids`, '$', @security_menu_id)
WHERE r.`menu_ids` IS NOT NULL AND JSON_VALID(r.`menu_ids`)
  AND (JSON_CONTAINS(r.`menu_ids`, '41', '$')
    OR JSON_CONTAINS(r.`menu_ids`, '43', '$'))
  AND NOT JSON_CONTAINS(r.`menu_ids`, CAST(@security_menu_id AS CHAR), '$');

-- ---------------------------------------------------------------------------
-- 5. 撤销系统管理员的「会议室信息」：菜单入口 + 功能权限
-- ---------------------------------------------------------------------------
SET @meeting_room_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu`
                             WHERE `menu_url` IN ('system/meeting-rooms','/system/meeting-rooms') LIMIT 1);

UPDATE `aoa_role_` r
SET r.`menu_ids` = JSON_REMOVE(
  r.`menu_ids`,
  JSON_UNQUOTE(JSON_SEARCH(r.`menu_ids`, 'one', CAST(@meeting_room_menu_id AS CHAR)))
)
WHERE r.`role_code` IN ('SYS_ADMIN','SYSTEM_ADMIN')
  AND @meeting_room_menu_id IS NOT NULL
  AND JSON_VALID(r.`menu_ids`)
  AND JSON_CONTAINS(r.`menu_ids`, CAST(@meeting_room_menu_id AS CHAR), '$');

DELETE rp FROM `aoa_role_permission` rp
JOIN `aoa_role_` r      ON r.`role_id` = rp.`role_id`
JOIN `aoa_permission` p ON p.`permission_id` = rp.`permission_id`
WHERE r.`role_code` IN ('SYS_ADMIN','SYSTEM_ADMIN')
  AND p.`permission_code` LIKE 'meeting:%';

-- ---------------------------------------------------------------------------
-- 6. 校验输出
-- ---------------------------------------------------------------------------
SELECT m.`menu_id`, m.`menu_name`, m.`menu_url`, m.`parent_id`, m.`menu_grade`, m.`sort_id`
FROM `aoa_sys_menu` m
WHERE m.`menu_url` IN ('/system/home','/system/personnel','/system/org','/system/config',
                       '/system/security','/system/dept-collaboration','/system/meeting-rooms',
                       'system/meeting-rooms','/system/dept','/system/role','/system/menu',
                       '/system/setting','/system/attendance-setting','/system/ai-setting',
                       '/system/audit','/system/permission-test')
ORDER BY m.`menu_grade`, m.`sort_id`, m.`menu_id`;

SELECT r.`role_id`, r.`role_name`, r.`role_code`,
       JSON_LENGTH(r.`menu_ids`) AS menu_cnt,
       JSON_CONTAINS(r.`menu_ids`, CAST(@meeting_room_menu_id AS CHAR), '$') AS has_meeting_room
FROM `aoa_role_` r
WHERE r.`role_code` = 'SYS_ADMIN';
