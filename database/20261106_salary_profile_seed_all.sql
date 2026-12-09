-- ============================================================
-- 薪酬档案全量初始化：给所有在职员工补档案（按职级薪酬阶梯）
-- 已存在档案的员工不覆盖（NOT EXISTS 保护）
-- 职级阶梯（position.level）：
--   1 总经理              基本 20000 / 岗位 8000
--   2 副总、中心总监       基本 15000 / 岗位 6000
--   3 部门经理            基本 11000 / 岗位 4000
--   4 副经理/总工/架构师   基本  9000 / 岗位 3000
--   5 主管/专员/工程师     基本  7000 / 岗位 2000
--   6 助理/初级            基本  6000 / 岗位 1500
--   无职位                基本  6000 / 岗位 1500
-- 社保/公积金缴费基数 = 基本工资 + 岗位工资
-- 生效日期统一 2026-01-01；专项附加扣除记 0（按员工实际情况后续调整）
-- ============================================================

INSERT INTO `aoa_salary_profile`
    (`user_id`, `basic_salary`, `post_salary`, `social_base`, `fund_base`, `special_deduction`, `effective_from`, `remark`, `create_time`)
SELECT u.`user_id`,
       t.`basic`, t.`post`, t.`basic` + t.`post`, t.`basic` + t.`post`, 0,
       '2026-01-01',
       '系统按职级初始化，请按实际薪酬核对调整',
       NOW()
FROM `aoa_user` u
LEFT JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
JOIN (
    SELECT 1 AS lvl, 20000.00 AS basic, 8000.00 AS post
    UNION ALL SELECT 2, 15000.00, 6000.00
    UNION ALL SELECT 3, 11000.00, 4000.00
    UNION ALL SELECT 4,  9000.00, 3000.00
    UNION ALL SELECT 5,  7000.00, 2000.00
    UNION ALL SELECT 6,  6000.00, 1500.00
    UNION ALL SELECT 0,  6000.00, 1500.00
) t ON t.`lvl` = COALESCE(p.`level`, 0)
WHERE u.`user_isoffice` = 1
  AND NOT EXISTS (SELECT 1 FROM `aoa_salary_profile` sp WHERE sp.`user_id` = u.`user_id`);
