-- ============================================================
-- 薪酬档案初始化：从历史工资条反推档案（仅一次）
-- 反推口径：基本/岗位工资直接取明细；社保基数 = 社保个人 ÷ 0.105（8%+2%+0.5%）；
--           公积金基数 = 公积金个人 ÷ 0.07；专项附加扣除记 0
-- 生效日期统一取 2026-01-01（保证结算历史月份可用），来源在 remark 标注
-- ============================================================

INSERT INTO `aoa_salary_profile`
    (`user_id`, `basic_salary`, `post_salary`, `social_base`, `fund_base`, `special_deduction`, `effective_from`, `remark`, `create_time`)
SELECT p.`user_id`,
       MAX(CASE WHEN i.`item_code` = 'BASIC_SALARY'    THEN i.`amount` END) AS basic_salary,
       MAX(CASE WHEN i.`item_code` = 'POST_SALARY'     THEN i.`amount` END) AS post_salary,
       ROUND(MAX(CASE WHEN i.`item_code` = 'SOCIAL_PERSONAL' THEN i.`amount` END) / 0.105, 2) AS social_base,
       ROUND(MAX(CASE WHEN i.`item_code` = 'FUND_PERSONAL'   THEN i.`amount` END) / 0.07,   2) AS fund_base,
       0,
       '2026-01-01',
       '由历史工资条初始化（社保/公积金基数按比例反推）',
       NOW()
FROM `aoa_payslip` p
JOIN `aoa_payslip_item` i ON i.`payslip_id` = p.`payslip_id`
WHERE p.`payslip_id` IN (SELECT MAX(`payslip_id`) FROM `aoa_payslip` GROUP BY `user_id`)
  AND NOT EXISTS (SELECT 1 FROM `aoa_salary_profile` sp WHERE sp.`user_id` = p.`user_id`)
GROUP BY p.`user_id`, p.`year`, p.`month`
HAVING basic_salary IS NOT NULL
   AND MAX(CASE WHEN i.`item_code` = 'SOCIAL_PERSONAL' THEN i.`amount` END) IS NOT NULL;
