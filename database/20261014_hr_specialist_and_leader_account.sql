-- ============================================================
-- 补人事专员账号 + 补公司领导梯队（总经理 / 副总经理）
-- 日期：2026-10-14
--
-- 背景（配合 ProcessFlowEngine 的单人节点收敛逻辑）：
--   1) 请假流程二级「人事审批」节点配置是 ROLE / HR_SPECIALIST / SINGLE。
--      旧实现会把人事角色下的所有人都解析成审批人，并给每人各建一条待审任务，
--      于是「人事部所有人都要审批」。引擎已改为 SINGLE 时收敛成唯一一人，
--      并优先挑「没参与过本流程」的人。人事部原本只有琪琪一名在编「人事专员」，
--      申请人回避后容易落在人事经理身上导致同人重复审批，因此再补一名人事专员。
--   2) 三级「公司领导审批」节点需要"总经理请假 -> 顺延给副总经理"的职级梯队，
--      库里原先只有一位公司领导（陈总，职位副总经理），既没有总经理也没有顺延对象。
--      这里把陈总升任总经理（position 总经理，level 1），并新增一名副总经理（level 2）。
--
-- 幂等：全部写入用 NOT EXISTS 防重，可重复执行。初始密码统一 123456。
-- ============================================================

-- ---------- 1. 陈总（boss）由副总经理升任总经理 ----------
UPDATE `aoa_user` u
SET u.`position_id` = (
  SELECT p.`position_id` FROM `aoa_position` p
  WHERE p.`name` = '总经理' AND p.`dept_id` = 1 LIMIT 1
)
WHERE u.`user_name` = 'boss'
  AND u.`position_id` <> (
    SELECT p2.`position_id` FROM `aoa_position` p2
    WHERE p2.`name` = '总经理' AND p2.`dept_id` = 1 LIMIT 1
  );

-- ---------- 2. 新增副总经理（公司领导）与人事专员账号 ----------
-- 列顺序：登录名, 姓名, 性别, 核心角色, 部门, 职位, 入职日期, 手机号
INSERT INTO `aoa_user` (`user_name`, `password`, `user_realname`, `user_sex`, `role_id`, `dept_id`,
                        `position_id`, `employment_type`, `account_status`, `registration_status`,
                        `user_isoffice`, `user_jointime`, `company_email`, `user_mobile`, `self_registered`)
SELECT t.`uname`, '123456', t.`rname`, t.`sex`, t.`role_id`, t.`dept_id`,
       (SELECT p.`position_id` FROM `aoa_position` p
        WHERE p.`name` = t.`pos` AND p.`dept_id` = t.`dept_id` LIMIT 1),
       'REGULAR', 'ACTIVE', 1, 1, t.`hire`,
       CONCAT(t.`uname`, '@oa.com'), t.`mobile`, 0
FROM (
  -- 公司领导梯队：副总经理（level 2），总经理请假时由他终审
  SELECT 'luyuan' AS `uname`, '陆远' AS `rname`, '男' AS `sex`, 7 AS `role_id`, 1 AS `dept_id`, '副总经理' AS `pos`, '2024-06-01' AS `hire`, '13800138021' AS `mobile`
  -- 人事部再补一名在编人事专员，避免申请人回避后落到人事经理身上
  UNION ALL SELECT 'fanling', '范玲', '女', 3, 5, '人事专员', '2025-11-03', '13800138022'
) t
WHERE NOT EXISTS (SELECT 1 FROM `aoa_user` u WHERE u.`user_name` = t.`uname`);

-- ---------- 3. 核心角色关联 ----------
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, u.`role_id`, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('luyuan', 'fanling')
  AND u.`role_id` IS NOT NULL
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = u.`role_id`
  );

-- ---------- 4. 新增人事专员授予「人事」职责（role_id=4 / HR_SPECIALIST）----------
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 4, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('fanling')
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 4
  );

-- ---------- 5. 校验 ----------
SELECT u.`user_id`, u.`user_name`, u.`user_realname`, d.`dept_name`, p.`name` AS position_name,
       p.`level` AS position_level, r.`role_code` AS core_role
FROM `aoa_user` u
LEFT JOIN `aoa_dept` d ON d.`dept_id` = u.`dept_id`
LEFT JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
LEFT JOIN `aoa_role_` r ON r.`role_id` = u.`role_id`
WHERE u.`user_name` IN ('boss', 'luyuan', 'fanling', 'qiqi')
ORDER BY u.`user_id`;

-- 公司领导梯队（用于三级节点职级顺延）
SELECT u.`user_id`, u.`user_name`, u.`user_realname`, p.`name` AS position_name, p.`level`
FROM `aoa_user` u
JOIN `aoa_user_role` ur ON ur.`user_id` = u.`user_id` AND ur.`is_active` = 1
JOIN `aoa_role_` r ON r.`role_id` = ur.`role_id` AND r.`role_code` = 'COMPANY_LEADER'
LEFT JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
ORDER BY p.`level`;

-- 人事审批候选人池（用于二级人事节点收敛）
SELECT u.`user_id`, u.`user_name`, u.`user_realname`, p.`name` AS position_name, p.`level`
FROM `aoa_user` u
JOIN `aoa_user_role` ur ON ur.`user_id` = u.`user_id` AND ur.`is_active` = 1
JOIN `aoa_role_` r ON r.`role_id` = ur.`role_id` AND r.`role_code` = 'HR_SPECIALIST'
LEFT JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
ORDER BY p.`level` DESC, u.`user_id`;
