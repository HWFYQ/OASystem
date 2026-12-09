-- 请假考勤明细表
-- 请假流程终审通过后，按工作日把请假展开成逐日明细；
-- 带薪/无薪由系统按请假类型自动判定，不采纳表单手填值。
-- 用途：考勤月度统计与环形图下钻、近七日趋势、工资结算无薪假扣款。
USE `oasys`;

CREATE TABLE IF NOT EXISTS `aoa_attendance_leave` (
  `leave_id`      BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  `process_id`    BIGINT        NOT NULL COMMENT '来源请假流程ID',
  `user_id`       BIGINT        NOT NULL COMMENT '请假人ID',
  `leave_date`    DATE          NOT NULL COMMENT '请假归属日期',
  `holiday_type`  VARCHAR(20)   DEFAULT NULL COMMENT '请假类型：年假/婚假/产假/陪产假/调休/事假/病假',
  `leave_days`    DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '当天折算请假天数',
  `paid_type`     VARCHAR(10)   NOT NULL COMMENT 'PAID带薪 UNPAID无薪',
  `start_time`    DATETIME      DEFAULT NULL COMMENT '请假开始时间',
  `end_time`      DATETIME      DEFAULT NULL COMMENT '请假结束时间',
  `apply_status`  VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待生效 APPLIED已生效 REJECTED已驳回 CANCELLED已撤销',
  `applied_by`    BIGINT        DEFAULT NULL COMMENT '生效操作人',
  `applied_time`  DATETIME      DEFAULT NULL COMMENT '生效时间',
  `created_time`  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`leave_id`),
  UNIQUE KEY `uk_leave_process_date` (`process_id`, `leave_date`),
  KEY `idx_leave_user_date` (`user_id`, `leave_date`),
  KEY `idx_leave_status` (`apply_status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='请假考勤明细（审批通过后按工作日展开，带薪/无薪按类型自动判定）';
