-- ============================================================
-- 全勤奖参数（2026-12-03）
-- 口径：全勤奖 200 元；当月有无薪假（事假/病假）或迟到/早退则不发；
--       带薪假（年假/婚假/产假/陪产假/调休）不影响全勤。
-- 幂等：INSERT IGNORE
-- ============================================================
INSERT IGNORE INTO aoa_salary_param (param_code, param_name, param_value, remark)
VALUES ('FULL_ATTENDANCE_BONUS', '全勤奖', 200.00, '当月无迟到、早退、无薪假时发放；带薪假不影响');

-- 校验
SELECT param_code, param_name, param_value FROM aoa_salary_param WHERE param_code = 'FULL_ATTENDANCE_BONUS';
