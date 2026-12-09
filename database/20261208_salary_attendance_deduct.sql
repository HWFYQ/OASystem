-- ============================================================
-- 2026-12-08 工资结算出勤扣款口径 + 历史请假数据回填
-- 1) 迟到/旷工扣款单价（结算口径配置页可见，结算时按实际考勤统计）
-- 2) 回填流程 1092：成毅 2026-11-18~20 病假 3 天，UNPAID，终审已通过
--    该流程在请假→考勤联动（20261123_attendance_leave.sql）上线前完成审批，
--    所以 aoa_attendance_leave 没有对应明细，11 月工资误发了全勤奖
-- 3) 同步 aoa_attends.holiday_days 并补齐请假考勤行
-- 幂等：参数 UPSERT；桥表按 (process_id, leave_date) UPSERT；
--       考勤行按 user_id + attend_date 判重，holiday_days 仅在为 0 时累加
-- ============================================================
USE `oasys`;

INSERT INTO aoa_salary_param (param_code, param_name, param_value, remark) VALUES
  ('LATE_DEDUCT_PER_TIME', '迟到扣款(元/次)', 50.000000, '按当月 aoa_attends.am_status_key=11 的迟到次数 × 单价扣款'),
  ('ABSENT_DEDUCT_PER_DAY', '旷工扣款(元/天)', 200.000000, '按当月 aoa_attends.status_key=14 的旷工天数 × 单价扣款')
ON DUPLICATE KEY UPDATE
  param_name = VALUES(param_name),
  param_value = VALUES(param_value),
  remark = VALUES(remark);

-- 1092 的 3 天无薪病假（11/18、11/19、11/20 均为工作日）
INSERT INTO aoa_attendance_leave
  (process_id, user_id, leave_date, holiday_type, leave_days, paid_type,
   start_time, end_time, apply_status, applied_by, applied_time, created_time)
VALUES
  (1092, 9, '2026-11-18', '病假', 1.00, 'UNPAID', '2026-11-18 09:00:00', '2026-11-20 18:00:00', 'APPLIED', 10, NOW(), NOW()),
  (1092, 9, '2026-11-19', '病假', 1.00, 'UNPAID', '2026-11-18 09:00:00', '2026-11-20 18:00:00', 'APPLIED', 10, NOW(), NOW()),
  (1092, 9, '2026-11-20', '病假', 1.00, 'UNPAID', '2026-11-18 09:00:00', '2026-11-20 18:00:00', 'APPLIED', 10, NOW(), NOW())
ON DUPLICATE KEY UPDATE
  leave_days = VALUES(leave_days),
  holiday_type = VALUES(holiday_type),
  paid_type = VALUES(paid_type),
  start_time = VALUES(start_time),
  end_time = VALUES(end_time),
  apply_status = 'APPLIED';

-- 已有打卡记录的日期累加假期天数（幂等：已加过就不再加）
UPDATE aoa_attends
SET holiday_days = COALESCE(holiday_days, 0) + 1
WHERE user_id = 9
  AND attend_date IN ('2026-11-18', '2026-11-19', '2026-11-20')
  AND COALESCE(holiday_days, 0) = 0;

-- 没有打卡记录的日期补一条请假考勤行（status_key=15 请假 / type_key=8）
INSERT INTO aoa_attends
  (user_id, attend_date, week_ofday, month_ofyear, holiday_days, holiday_start, remark, status_key, type_key)
SELECT 9, d.dt, d.wd, '2026-11', 1.00, d.dt, '请假审批#1092，病假，无薪', 15, 8
FROM (
  SELECT '2026-11-18' AS dt, '星期三' AS wd
  UNION ALL SELECT '2026-11-19', '星期四'
  UNION ALL SELECT '2026-11-20', '星期五'
) d
WHERE NOT EXISTS (
  SELECT 1 FROM (SELECT user_id, attend_date FROM aoa_attends) a
  WHERE a.user_id = 9 AND a.attend_date = d.dt
);

-- 校验
SELECT param_code, param_name, param_value FROM aoa_salary_param
 WHERE param_code IN ('LATE_DEDUCT_PER_TIME', 'ABSENT_DEDUCT_PER_DAY');
SELECT leave_id, process_id, user_id, leave_date, holiday_type, leave_days, paid_type, apply_status
  FROM aoa_attendance_leave WHERE process_id = 1092 ORDER BY leave_date;
SELECT attends_id, user_id, attend_date, holiday_days, status_key, type_key, remark
  FROM aoa_attends WHERE user_id = 9 AND attend_date BETWEEN '2026-11-18' AND '2026-11-20' ORDER BY attend_date;
