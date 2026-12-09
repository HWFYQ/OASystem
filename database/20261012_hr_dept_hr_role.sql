-- ============================================================
-- 为人事部全体在岗正式员工授予「人事」职责（role_id=4 / HR_SPECIALIST）
-- 日期：2026-10-12
--
-- 说明：
--   1) 只补缺失的关系，已存在的不重复插入（NOT EXISTS），幂等可重复执行。
--   2) 排除：非 ACTIVE 账号；实习生（employment_type=INTERN，按角色模型
--      实习生不得承担需担责的业务职责）。
--   3) source=MANUAL（手工指派）。后端 updateUser 走"现有角色列表 +
--      ensureFunctionalRolesForPosition 只增不删"，因此这批手工指派的关系
--      在用户后续被编辑保存时不会被清除。
--   4) 只加职责，不动核心角色（部门经理 / 普通员工）。
-- ============================================================

INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `valid_until`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 4, CURDATE(), NULL, 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`dept_id` = 5
  AND u.`account_status` = 'ACTIVE'
  AND u.`employment_type` <> 'INTERN'
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_user_role` ur
    WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 4
  );

-- 结果校验：人事部全员及其完整角色
SELECT u.`user_id`, u.`user_realname`, p.`name` AS position_name,
       GROUP_CONCAT(r.`role_name` ORDER BY r.`role_type` SEPARATOR '、') AS roles
FROM `aoa_user` u
LEFT JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
JOIN `aoa_user_role` ur ON ur.`user_id` = u.`user_id`
JOIN `aoa_role_` r ON r.`role_id` = ur.`role_id`
WHERE u.`dept_id` = 5
GROUP BY u.`user_id`, u.`user_realname`, p.`name`
ORDER BY u.`user_id`;
