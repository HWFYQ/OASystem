-- ============================================================
-- 演示数据：琪琪(userId=7) 2026-11 事假 1 天，审批终审通过
-- 模拟 ProcessServiceImpl.applyHolidayToAttendance 写入的桥表记录
-- 幂等：先删后插
-- ============================================================
DELETE FROM aoa_attendance_leave WHERE process_id = 999001;

INSERT INTO aoa_attendance_leave
    (process_id, user_id, leave_date, holiday_type, leave_days, paid_type,
     start_time, end_time, apply_status, applied_by, applied_time, created_time)
VALUES
    (999001, 7, '2026-11-12', '事假', 1.00, 'UNPAID',
     '2026-11-12 09:00:00', '2026-11-12 18:00:00', 'APPLIED', 1, NOW(), NOW());

-- 校验
SELECT leave_id, user_id, leave_date, holiday_type, paid_type, apply_status
FROM aoa_attendance_leave WHERE process_id = 999001;
