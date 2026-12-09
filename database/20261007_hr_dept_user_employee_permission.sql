-- ============================================================
-- 人事部全员获得与系统管理员一致的用户管理 / 员工信息权限
-- 日期：2026-10-07
--
-- 背景：
--   1) 人事专员(role 4)只有 system:user:read，缺少 system:user:write，
--      无法新增/编辑/删除/重置密码等用户维护操作。
--   2) 人事部(dept 5)成员当前角色不统一（部门经理 / 普通员工 / 人事专员），
--      只有部分人拥有人事专员角色，导致同部门权限不一致。
--
--   3) 人事专员角色的菜单里没有「用户管理」(menu_id=11)，
--      即使有权限码，侧边栏也没有入口，需要一并补上。
--
-- 处理：
--   1) 人事专员角色补齐用户管理 + 员工信息全套权限码
--   2) 仅向人事部中职位为「人事专员」的成员授予人事专员角色（已分配的不重复插入）
--      原有角色（部门经理/普通员工）保留，权限取并集。
--   3) 人事专员角色菜单补挂「用户管理」入口
-- ============================================================

SET @hr_dept_id = 5;   -- 人事部 aoa_dept.dept_id
SET @hr_role_id = 4;   -- 人事专员 aoa_role_.role_id
SET @user_menu_id = 11;-- 用户管理 aoa_sys_menu.menu_id

-- 1) 人事专员补齐「用户管理 / 员工信息」权限码（与系统管理员一致）
INSERT INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT @hr_role_id, p.`permission_id`
FROM `aoa_permission` p
WHERE p.`permission_code` IN (
    'system:user:read',      -- 查看用户
    'system:user:write',     -- 维护用户（新增/编辑/删除/重置密码/分配角色）
    'system:employee:read',  -- 查看员工档案
    'system:employee:import',-- 导入员工档案
    'system:employee:review',-- 审核员工档案
    'system:employee:delete' -- 删除员工档案
)
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_role_permission` rp
    WHERE rp.`role_id` = @hr_role_id AND rp.`permission_id` = p.`permission_id`
  );

-- 2) 授予人事专员角色：仅限人事部中职位为「人事专员」的成员（幂等，重复执行不会产生脏数据）
--    2026-10-12 修正：原先按「人事部全员」授予，导致人事经理、培训专员也被算作人事专员职责，
--    一个部门出现多个「人事专员」。职责应跟随岗位，而不是跟随部门。
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `create_time`)
SELECT u.`user_id`, @hr_role_id, CURRENT_DATE, 1, 'POSITION_RULE', NOW()
FROM `aoa_user` u
JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
WHERE u.`dept_id` = @hr_dept_id
  AND p.`name` = '人事专员'
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_user_role` ur
    WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = @hr_role_id
  );

-- 3) 人事专员角色菜单补挂「用户管理」入口（幂等）
UPDATE `aoa_role_`
SET `menu_ids` = JSON_ARRAY_APPEND(`menu_ids`, '$', @user_menu_id)
WHERE `role_id` = @hr_role_id
  AND JSON_VALID(`menu_ids`)
  AND NOT JSON_CONTAINS(`menu_ids`, CAST(@user_menu_id AS CHAR), '$');
