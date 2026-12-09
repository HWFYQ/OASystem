-- ============================================================
-- 各部门补充副经理 + 增补员工（演示数据）
-- 日期：2026-10-12
--
-- 设计说明：
--   1) 职位表原无"副经理"职级，先按部门新建（level=4，低于经理 3、高于专员 5/6）。
--      总经办不建——已有"副总经理"（陈总，level=2），语义重复。
--   2) 副经理的核心角色取「部门经理」(role_id=2)，而非「普通员工」。
--      理由：副经理需能代行一级审批；若只挂普通员工，该头衔在流程里不生效。
--      如不需要副经理参与审批，把下面对应行的 role_id 由 2 改成 3 即可。
--   3) 熊涛（user_id=8）由「研发经理」改任「研发副经理」，核心角色保持部门经理不变，
--      研发部形成"李四(经理) + 熊涛(副经理)"配置。
--   4) 职能职责按部门属性同步授予：人事部全体（含副经理、专员）→「人事」(4)；
--      财务副经理 →「财务」(6)；行政副经理 →「行政」(8)。与既有数据口径一致。
--   5) 全部写入用 NOT EXISTS 防重，脚本幂等，可重复执行。
--   6) 初始密码统一 123456（与库内既有账号一致，明文存储）。
--   7) 不写 aoa_employee 档案表——该表是入职登记/档案，不是账号的必需依赖，
--      需要档案时再单独补。
-- ============================================================

-- ---------- 1. 新建副经理职位（按部门） ----------
INSERT INTO `aoa_position` (`name`, `level`, `describe`, `dept_id`, `create_time`)
SELECT t.`name`, 4, '协助部门经理管理部门日常工作与业务审批', t.`dept_id`, NOW()
FROM (
  SELECT '研发副经理' AS `name`, 2 AS `dept_id`
  UNION ALL SELECT '财务副经理', 3
  UNION ALL SELECT '市场副经理', 4
  UNION ALL SELECT '人事副经理', 5
  UNION ALL SELECT '销售副经理', 8
  UNION ALL SELECT '业务副经理', 9
  UNION ALL SELECT '行政副经理', 10
) t
WHERE NOT EXISTS (
  SELECT 1 FROM `aoa_position` p WHERE p.`name` = t.`name` AND p.`dept_id` = t.`dept_id`
);

-- ---------- 2. 熊涛改任研发副经理（user_id=8） ----------
UPDATE `aoa_user`
SET `position_id` = (
  SELECT p.`position_id` FROM `aoa_position` p
  WHERE p.`name` = '研发副经理' AND p.`dept_id` = 2 LIMIT 1
)
WHERE `user_id` = 8;

-- ---------- 3. 新增用户 ----------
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
  -- 副经理（核心角色 = 部门经理 2）
  SELECT 'zhengxue' AS `uname`, '郑雪' AS `rname`, '女' AS `sex`, 2 AS `role_id`, 3 AS `dept_id`, '财务副经理' AS `pos`, '2025-03-10' AS `hire`, '13800138001' AS `mobile`
  UNION ALL SELECT 'hejing',   '何静', '女', 2,  4, '市场副经理', '2025-05-06', '13800138002'
  UNION ALL SELECT 'sunyue',   '孙悦', '女', 2,  5, '人事副经理', '2024-11-18', '13800138003'
  UNION ALL SELECT 'maqiang',  '马强', '男', 2,  8, '销售副经理', '2025-07-01', '13800138004'
  UNION ALL SELECT 'wutong',   '吴桐', '男', 2,  9, '业务副经理', '2025-08-12', '13800138005'
  UNION ALL SELECT 'linwei',   '林薇', '女', 2, 10, '行政副经理', '2025-02-24', '13800138006'
  -- 员工（核心角色 = 普通员工 3）
  UNION ALL SELECT 'chenhao',  '陈昊', '男', 3,  2, '研发工程师',   '2024-07-15', '13800138007'
  UNION ALL SELECT 'liuyang',  '刘洋', '男', 3,  2, '测试工程师',   '2025-03-03', '13800138008'
  UNION ALL SELECT 'sunqian',  '孙倩', '女', 3,  3, '出纳',         '2024-09-09', '13800138009'
  UNION ALL SELECT 'limo',     '李默', '男', 3,  3, '财务分析师',   '2025-06-16', '13800138010'
  UNION ALL SELECT 'yangfan',  '杨帆', '男', 3,  4, '市场专员',     '2025-04-21', '13800138011'
  UNION ALL SELECT 'xulei',    '徐蕾', '女', 3,  4, '客户经理',     '2024-12-02', '13800138012'
  UNION ALL SELECT 'heyu',     '何雨', '女', 3,  5, '招聘专员',     '2025-09-08', '13800138013'
  UNION ALL SELECT 'zhengnan', '郑楠', '女', 3,  5, '薪酬绩效专员', '2025-01-13', '13800138014'
  UNION ALL SELECT 'zhaopeng', '赵鹏', '男', 3,  8, '客户经理',     '2025-05-19', '13800138015'
  UNION ALL SELECT 'sunli',    '孙丽', '女', 3,  8, '销售专员',     '2025-10-20', '13800138016'
  UNION ALL SELECT 'qianming', '钱明', '男', 3,  9, '业务专员',     '2025-06-30', '13800138017'
  UNION ALL SELECT 'zhoutao',  '周涛', '男', 3,  9, '业务助理',     '2026-01-05', '13800138018'
  UNION ALL SELECT 'zhengkai', '郑凯', '男', 3, 10, '行政专员',     '2025-08-25', '13800138019'
  UNION ALL SELECT 'xunuo',    '许诺', '女', 3,  1, '总经理助理',   '2024-10-08', '13800138020'
) t
WHERE NOT EXISTS (SELECT 1 FROM `aoa_user` u WHERE u.`user_name` = t.`uname`);

-- ---------- 4. 核心角色关联（按各用户的 role_id 写入） ----------
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, u.`role_id`, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN (
  'zhengxue','hejing','sunyue','maqiang','wutong','linwei',
  'chenhao','liuyang','sunqian','limo','yangfan','xulei','heyu','zhengnan',
  'zhaopeng','sunli','qianming','zhoutao','zhengkai','xunuo'
)
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = u.`role_id`
);

-- ---------- 5. 职能职责授予 ----------
-- 人事部全员 → 人事(4)：副经理孙悦 + 新专员何雨、郑楠（与既有"人事部人人有人事职责"口径一致）
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 4, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('sunyue','heyu','zhengnan')
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 4
);

-- 财务副经理 → 财务(6)
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 6, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('zhengxue')
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 6
);

-- 行政副经理 → 行政(8)
INSERT INTO `aoa_user_role` (`user_id`, `role_id`, `valid_from`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, 8, CURDATE(), 1, 'MANUAL', 1
FROM `aoa_user` u
WHERE u.`user_name` IN ('linwei')
AND NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur WHERE ur.`user_id` = u.`user_id` AND ur.`role_id` = 8
);

-- ---------- 6. 校验：按部门列出全员 ----------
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
