-- ============================================================
-- 人脸管理上线：权限 / 菜单 / 人事经理职责角色 / 人员授权
-- 日期：2026-10-15
--
-- 归属口径：
--   1) 人脸底库的日常管理归「人事」——人事经理(HR_MANAGER) 与 人事专员(HR_SPECIALIST)。
--   2) 系统管理员只管规则（系统配置 → 考勤设置里的 face_* 开关与阈值），
--      不参与名单数据；这里仅把人脸管理菜单挂给他，作为员工离职/账号异常时的兜底入口。
--   3) 人脸管理菜单挂在「考勤日程」下，与打卡记录/打卡统计/定位核验同级。
--   4) 「人事经理」此前没有独立角色：库里是 DEPT_MANAGER 核心角色 + 人事经理岗位。
--      按项目既有的 FUNCTIONAL 附加职责模型新增 HR_MANAGER 角色并按岗位指派，
--      避免直接给 DEPT_MANAGER 授权导致全国部门经理都能看人脸名单。
--   5) 岗位范围：人事经理、人事副经理（副职可代行职责）。
--
-- 脚本幂等，可重复执行。
-- ============================================================

SET NAMES utf8mb4;

-- 1) 权限：查看 / 维护人脸底库 ------------------------------------------------
INSERT INTO `aoa_permission`
  (`permission_code`, `permission_name`, `module`, `description`)
VALUES
  ('attendance:face:read',   '查看人脸底库', 'attendance', '查询员工人脸录入情况与人脸校验流水'),
  ('attendance:face:manage', '维护人脸底库', 'attendance', '发送录脸催办通知、重置或删除员工人脸底库')
ON DUPLICATE KEY UPDATE
  `permission_name` = VALUES(`permission_name`),
  `module` = VALUES(`module`),
  `description` = VALUES(`description`);

SET @face_read_id   = (SELECT `permission_id` FROM `aoa_permission` WHERE `permission_code` = 'attendance:face:read');
SET @face_manage_id = (SELECT `permission_id` FROM `aoa_permission` WHERE `permission_code` = 'attendance:face:manage');

-- 2) 菜单：考勤日程(3) → 人脸管理 --------------------------------------------
INSERT INTO `aoa_sys_menu`
  (`menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`)
SELECT '人脸管理', 'Camera', 'attendance/face', 3, 7, 2, 'C', 'true', 'attendance:face:read'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url` = 'attendance/face');

SET @face_menu_id = (SELECT `menu_id` FROM `aoa_sys_menu` WHERE `menu_url` = 'attendance/face' LIMIT 1);

-- 3) FUNCTIONAL 角色：人事经理 ------------------------------------------------
SET @hr_manager_count = (SELECT COUNT(*) FROM `aoa_role_` WHERE `role_code` = 'HR_MANAGER');

INSERT INTO `aoa_role_`
  (`role_name`, `role_code`, `role_type`, `role_value`, `create_time`, `role_describe`, `data_scope`, `menu_ids`)
SELECT
  '人事经理', 'HR_MANAGER', 'FUNCTIONAL', 9, NOW(),
  '人脸底库与考勤校验凭据管理', 'ALL',
  (SELECT `menu_ids` FROM `aoa_role_` WHERE `role_code` = 'HR_SPECIALIST')
FROM DUAL
WHERE @hr_manager_count = 0;

UPDATE `aoa_role_`
SET `role_name` = '人事经理',
    `role_type` = 'FUNCTIONAL',
    `role_describe` = '人脸底库与考勤校验凭据管理',
    `data_scope` = 'ALL'
WHERE `role_code` = 'HR_MANAGER';

SET @hr_manager_id = (SELECT `role_id` FROM `aoa_role_` WHERE `role_code` = 'HR_MANAGER');

-- 4) 菜单可见性：人事专员 + 人事经理 + 系统管理员（兜底）----------------------
UPDATE `aoa_role_`
SET `menu_ids` = CAST(JSON_ARRAY_APPEND(CAST(`menu_ids` AS JSON), '$', @face_menu_id) AS CHAR)
WHERE `role_code` IN ('HR_SPECIALIST', 'HR_MANAGER', 'SYS_ADMIN')
  AND JSON_CONTAINS(CAST(`menu_ids` AS JSON), CAST(@face_menu_id AS JSON), '$') = 0;

-- 5) 功能权限：人事专员与人事经理都给「查看 + 维护」---------------------------
INSERT INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p
  ON p.`permission_code` IN ('attendance:face:read', 'attendance:face:manage')
WHERE r.`role_code` IN ('HR_SPECIALIST', 'HR_MANAGER')
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_role_permission` rp
    WHERE rp.`role_id` = r.`role_id` AND rp.`permission_id` = p.`permission_id`
  );

-- 系统管理员作为平台 owner 兜底：只给查看与维护，日常不动
INSERT INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p
  ON p.`permission_code` IN ('attendance:face:read', 'attendance:face:manage')
WHERE r.`role_code` = 'SYS_ADMIN'
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_role_permission` rp
    WHERE rp.`role_id` = r.`role_id` AND rp.`permission_id` = p.`permission_id`
  );

-- 6) 按岗位指派人事经理职责（人事经理 / 人事副经理，在职且账号可用）----------
INSERT INTO `aoa_user_role`
  (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `create_time`)
SELECT u.`user_id`, @hr_manager_id, CURRENT_DATE, 1, 'POSITION_RULE', NOW()
FROM `aoa_user` u
JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
WHERE p.`name` IN ('人事经理', '人事副经理')
  AND u.`account_status` = 'ACTIVE'
  AND COALESCE(u.`employment_type`, '') <> 'INTERN'
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_user_role` ur
    WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = @hr_manager_id
  );

-- 7) 校验输出 ----------------------------------------------------------------
SELECT @face_menu_id AS face_menu_id, @hr_manager_id AS hr_manager_role_id;
SELECT `menu_id`, `menu_name`, `menu_url`, `parent_id`, `sort_id`, `perm_code`
FROM `aoa_sys_menu` WHERE `menu_url` = 'attendance/face';
SELECT u.`user_id`, u.`user_name`, COALESCE(u.`user_realname`, u.`user_name`) AS real_name,
       p.`name` AS position_name, r.`role_name` AS core_role
FROM `aoa_user_role` ur
JOIN `aoa_user` u ON u.`user_id` = ur.`user_id`
JOIN `aoa_role_` rr ON rr.`role_id` = ur.`role_id`
LEFT JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
LEFT JOIN `aoa_role_` r ON r.`role_id` = u.`role_id`
WHERE rr.`role_code` = 'HR_MANAGER' AND ur.`is_active` = 1;
