-- ============================================================
-- 补正职部门经理 + 各部门增补员工 + 补齐职能职责
-- 日期：2026-10-12
--
-- 本次内容：
--   1) 行政部专员郑凯补授「行政」职责(8)，与周敏口径一致。
--   2) 财务 / 市场 / 销售 / 业务 四个部门此前只有副经理，补正职部门经理各 1 人，
--      职位直接用职位表里已有的「财务经理 / 市场经理 / 销售经理 / 业务经理」。
--   3) 各部门再增补 1~2 名员工。
--   4) 职能职责按部门属性授予（与上轮口径一致）：
--        人事部新人 → 人事(4)；财务部新人及财务经理 → 财务(6)；行政部新人 → 行政(8)。
--      市场 / 销售 / 业务 / 研发 / 总经办没有对应的职能角色，故不授予。
--   5) 全部 NOT EXISTS 防重，脚本幂等，可重复执行。初始密码统一 123456。
-- ============================================================

-- ---------- 1. 新增用户 ----------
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
  -- 正职部门经理（核心角色 = 部门经理 2）
  SELECT 'zhaoming' AS `uname`, '赵明' AS `rname`, '男' AS `sex`, 2 AS `role_id`, 3 AS `dept_id`, '财务经理' AS `pos`, '2023-06-01' AS `hire`, '13800138021' AS `mobile`
  UNION ALL SELECT 'hanxue',   '韩雪', '女', 2,  4, '市场经理', '2023-08-14', '13800138022'
  UNION ALL SELECT 'guoqiang', '郭强', '男', 2,  8, '销售经理', '2024-02-19', '13800138023'
  UNION ALL SELECT 'tianlei',  '田磊', '男', 2,  9, '业务经理', '2024-04-08', '13800138024'
  -- 员工（核心角色 = 普通员工 3）
  UNION ALL SELECT 'linjing',  '林静', '女', 3,  1, '战略规划经理', '2024-05-20', '13800138025'
  UNION ALL SELECT 'zhoulin',  '周琳', '女', 3,  2, '产品经理',     '2024-03-11', '13800138026'
  UNION ALL SELECT 'yangguang','杨光', '男', 3,  2, '技术架构师',   '2023-11-27', '13800138027'
  UNION ALL SELECT 'heli',     '何丽', '女', 3,  3, '会计专员',     '2024-08-05', '13800138028'
  UNION ALL SELECT 'luojing',  '罗静', '女', 3,  3, '会计',         '2025-02-17', '13800138029'
  UNION ALL SELECT 'gaoyuan',  '高远', '男', 3,  4, '市场专员',     '2025-07-14', '13800138030'
  UNION ALL SELECT 'qinyue',   '秦悦', '女', 3,  4, '客户经理',     '2024-10-29', '13800138031'
  UNION ALL SELECT 'chenxi',   '陈曦', '女', 3,  5, '招聘专员',     '2025-04-07', '13800138032'
  UNION ALL SELECT 'liuting',  '刘婷', '女', 3,  5, '培训专员',     '2024-09-16', '13800138033'
  UNION ALL SELECT 'xugang',   '徐刚', '男', 3,  8, '客户经理',     '2025-01-21', '13800138034'
  UNION ALL SELECT 'wanglei',  '汪磊', '男', 3,  8, '销售专员',     '2025-11-10', '13800138035'
  UNION ALL SELECT 'shilei',   '施磊', '男', 3,  9, '业务专员',     '2025-03-25', '13800138036'
  UNION ALL SELECT 'yuyang',   '于洋', '男', 3,  9, '业务专员',     '2025-09-01', '13800138037'
  UNION ALL SELECT 'cuiying',  '崔颖', '女', 3, 10, '行政专员',     '2024-12-16', '13800138038'
  UNION ALL SELECT 'fanyu',    '范宇', '男', 3, 10, '行政专员',     '2025-05-12', '13800138039'
) t
WHERE NOT EXISTS (SELECT 1 FROM `aoa_user` u WHERE u.`user_name` = t.`uname`);

-- ---------- 2. 核心角色关联 ----------
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, u.`role_id`, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN (
  'zhaoming','hanxue','guoqiang','tianlei',
  'linjing','zhoulin','yangguang','heli','luojing','gaoyuan','qinyue',
  'chenxi','liuting','xugang','wanglei','shilei','yuyang','cuiying','fanyu'
)
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = u.`role_id`
);

-- ---------- 3. 职能职责授予 ----------
-- 人事部新人 → 人事(4)
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 4, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('chenxi','liuting')
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 4
);

-- 财务部新人 + 财务经理 → 财务(6)
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 6, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('heli','luojing','zhaoming')
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 6
);

-- 行政部新人崔颖、范宇 + 此前遗漏的郑凯 → 行政(8)
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 8, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('cuiying','fanyu','zhengkai')
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 8
);

-- ---------- 4. 校验：按部门列出全员 ----------
SELECT d.`dept_name`, u.`user_id`, u.`user_name`, u.`user_realname`,
       p.`name` AS position_name,
       GROUP_CONCAT(r.`role_name` ORDER BY r.`role_type` SEPARATOR '、') AS roles
FROM `aoa_user` u
LEFT JOIN `aoa_dept` d ON d.`dept_id` = u.`dept_id`
LEFT JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
LEFT JOIN `aoa_user_role` ur ON ur.`user_id` = u.`user_id`
LEFT JOIN `aoa_role_` r ON r.`role_id` = ur.`role_id`
GROUP BY d.`dept_name`, u.`user_id`, u.`user_name`, u.`user_realname`, p.`name`
ORDER BY u.`dept_id`, u.`user_id`;
