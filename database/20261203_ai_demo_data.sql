-- ============================================================
-- AI 工作洞察功能测试数据（2026-12-03）
--
-- 目的：库里历史数据集中在 2026 年 9-10 月，本周（11-30 至 12-03）
-- 没有任何考勤、任务、流程、会议记录，导致周报统计全是 0，
-- 功能看不出效果。这里给测试账号补一批本周数据。
--
-- 目标账号：songjia（user_id = 6，宋佳），该账号同时具备
--   process:review（11 条待办）、ai:summary:weekly、process:analysis:bottleneck
-- 测周报、批量预审、效率分析都用它。
--
-- 可重复执行：插入前先删掉本脚本产生的本周数据。
-- 清理方式见文件末尾。
-- ============================================================

SET @uid = 6;
SET @weekStart = '2026-11-30';
SET @weekEnd = '2026-12-03';

-- ---------- 1. 清理旧数据（保证幂等） ----------
DELETE FROM `aoa_attends`  WHERE `user_id` = @uid AND `attend_date` BETWEEN @weekStart AND @weekEnd;
DELETE FROM `aoa_task`     WHERE `task_user_id` = @uid AND `task_describe` LIKE '%[AI测试数据]%';
DELETE FROM `aoa_process`  WHERE `user_id` = @uid AND `form_json` LIKE '%[AI测试数据]%';
DELETE FROM `aoa_meeting`  WHERE `theme` LIKE '[AI测试数据]%';

-- ---------- 2. 考勤：3 天出勤 + 1 天迟到 + 1 天请假 ----------
-- 时间口径与 attends 表现有数据一致：am_status_key/pm_status_key = 10 正常、11 迟到
INSERT INTO `aoa_attends`
  (`user_id`, `attend_date`, `am_time`, `am_status_key`, `pm_time`, `pm_status_key`,
   `attend_hmtime`, `week_ofday`, `month_ofyear`, `status_key`, `holiday_days`, `type_key`, `remark`)
VALUES
  (@uid, '2026-11-30', '2026-11-30 08:56:00', '10', '2026-11-30 18:32:00', '10',
   '9.6', '1', '2026-12', '10', 0.00, '1', '[AI测试数据] 正常出勤'),
  (@uid, '2026-12-01', '2026-12-01 09:24:00', '11', '2026-12-01 18:10:00', '10',
   '8.8', '2', '2026-12', '11', 0.00, '1', '[AI测试数据] 迟到24分钟'),
  (@uid, '2026-12-02', NULL, NULL, NULL, NULL,
   NULL, '3', '2026-12', '14', 1.00, '2', '[AI测试数据] 事假1天'),
  (@uid, '2026-12-03', '2026-12-03 08:50:00', '10', NULL, NULL,
   NULL, '4', '2026-12', '10', 0.00, '1', '[AI测试数据] 上午出勤');

-- ---------- 3. 任务：2 条已完成 + 1 条进行中 + 1 条未开始 ----------
-- 状态码：30 未开始 / 31 进行中 / 32 已完成 / 35 已逾期
INSERT INTO `aoa_task`
  (`task_title`, `task_describe`, `task_user_id`, `type_key`, `status_key`,
   `task_publish_time`, `task_end_time`, `task_finish_time`, `task_is_cancel`, `tick`)
VALUES
  ('[AI测试] 完成 Q4 需求梳理文档', '[AI测试数据] 汇总各部门 Q4 需求并输出评审稿',
   @uid, '1', '32', '2026-11-30 09:30:00', '2026-12-02 18:00:00', '2026-12-02 16:40:00', 0, 0),
  ('[AI测试] 整理客户回访记录', '[AI测试数据] 汇总 10 月客户回访结果',
   @uid, '1', '32', '2026-11-30 10:00:00', '2026-12-03 12:00:00', '2026-12-03 11:20:00', 0, 0),
  ('[AI测试] 输出月度经营分析初稿', '[AI测试数据] 含收入、成本、人效三部分',
   @uid, '2', '31', '2026-12-01 09:00:00', '2026-12-10 18:00:00', NULL, 0, 0),
  ('[AI测试] 梳理供应商结算清单', '[AI测试数据] 与财务核对 11 月结算差异',
   @uid, '2', '30', '2026-12-02 14:00:00', '2026-12-15 18:00:00', NULL, 0, 0);

-- ---------- 4. 流程：2 条通过 + 1 条审批中 + 1 条驳回 ----------
-- 状态码：1 待审批 / 2 审批中 / 3 已通过 / 4 已拒绝 / 5 已完成
INSERT INTO `aoa_process`
  (`process_type`, `process_name`, `user_id`, `dept_id`, `status_key`, `current_approver_id`,
   `apply_time`, `end_time`, `days`, `total_money`, `form_json`,
   `current_approver_stage`, `current_node_code`, `urge_count`)
VALUES
  ('holiday', '[AI测试] 请假申请 - 事假半天', @uid, 5, '3', NULL,
   '2026-11-30 10:20:00', '2026-11-30 15:40:00', 0.50, 0,
   '{"reason":"[AI测试数据] 家中事务需要处理","days":0.5}', 3, 'END', 0),
  ('bursement', '[AI测试] 报销申请 - 差旅费 2860 元', @uid, 5, '3', NULL,
   '2026-12-01 09:15:00', '2026-12-02 10:05:00', 0, 2860.00,
   '{"reason":"[AI测试数据] 11 月华东区客户拜访差旅","money":2860}', 3, 'END', 0),
  ('evection', '[AI测试] 出差申请 - 上海 3 天', @uid, 5, '2', 6,
   '2026-12-02 15:30:00', NULL, 3, 4200.00,
   '{"reason":"[AI测试数据] 参加行业解决方案交流会","days":3}', 1, 'LEADER', 0),
  ('overtime', '[AI测试] 加班申请 - 12 月 2 日晚', @uid, 5, '4', NULL,
   '2026-12-02 19:10:00', '2026-12-02 21:00:00', 0, 0,
   '{"reason":"[AI测试数据] 版本上线支持","hours":3}', 2, 'REJECT', 0);

-- ---------- 5. 会议：2 场，合计 2.5 小时 ----------
INSERT INTO `aoa_meeting`
  (`meeting_no`, `meeting_mode`, `theme`, `host_user_id`, `participant_ids`,
   `start_time`, `end_time`, `status`, `create_by`, `is_deleted`)
VALUES
  ('AI-TEST-M001', 'OFFLINE', '[AI测试数据] Q4 需求评审会', @uid, JSON_ARRAY(6, 7, 11),
   '2026-12-01 10:00:00', '2026-12-01 11:00:00', 'FINISHED', @uid, 0),
  ('AI-TEST-M002', 'OFFLINE', '[AI测试数据] 客户项目周例会', 10, JSON_ARRAY(6, 10),
   '2026-12-02 14:00:00', '2026-12-02 15:30:00', 'FINISHED', 10, 0);

-- ---------- 6. 校验 ----------
SELECT '考勤' AS 类别, COUNT(*) AS 条数, SUM(holiday_days) AS 请假天数
FROM aoa_attends WHERE user_id = @uid AND attend_date BETWEEN @weekStart AND @weekEnd
UNION ALL
SELECT '任务', COUNT(*), NULL FROM aoa_task
WHERE task_user_id = @uid AND task_describe LIKE '%[AI测试数据]%'
UNION ALL
SELECT '流程', COUNT(*), SUM(total_money) FROM aoa_process
WHERE user_id = @uid AND form_json LIKE '%[AI测试数据]%'
UNION ALL
SELECT '会议', COUNT(*), NULL FROM aoa_meeting WHERE theme LIKE '[AI测试数据]%';

-- ============================================================
-- 清理（测完想恢复原状时单独执行）：
--   DELETE FROM aoa_attends WHERE user_id = 6 AND attend_date BETWEEN '2026-11-30' AND '2026-12-03';
--   DELETE FROM aoa_task     WHERE task_user_id = 6 AND task_describe LIKE '%[AI测试数据]%';
--   DELETE FROM aoa_process  WHERE user_id = 6 AND form_json LIKE '%[AI测试数据]%';
--   DELETE FROM aoa_meeting  WHERE theme LIKE '[AI测试数据]%';
-- ============================================================
