-- 考勤作息配置与上下班独立状态
USE `oasys`;

CREATE TABLE IF NOT EXISTS `aoa_attendance_setting` (
  `setting_id`       BIGINT      NOT NULL,
  `work_start_time`  VARCHAR(5)  NOT NULL DEFAULT '09:00',
  `work_end_time`    VARCHAR(5)  NOT NULL DEFAULT '18:00',
  `updated_by`       BIGINT      DEFAULT NULL,
  `update_time`      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`setting_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考勤上下班时间配置';

INSERT INTO `aoa_attendance_setting`
  (`setting_id`, `work_start_time`, `work_end_time`, `updated_by`)
VALUES (1, '09:00', '18:00', NULL)
ON DUPLICATE KEY UPDATE `setting_id` = VALUES(`setting_id`);

ALTER TABLE `aoa_attends`
  ADD COLUMN `am_status_key` VARCHAR(50) DEFAULT NULL COMMENT '上班状态：10正常，11迟到' AFTER `am_time`,
  ADD COLUMN `pm_status_key` VARCHAR(50) DEFAULT NULL COMMENT '下班状态：10正常，12早退' AFTER `pm_time`;

UPDATE `aoa_attends` a
JOIN `aoa_attendance_setting` s ON s.setting_id = 1
SET a.am_status_key = CASE
      WHEN a.am_time IS NULL THEN NULL
      WHEN TIME(a.am_time) > STR_TO_DATE(s.work_start_time, '%H:%i') THEN '11'
      ELSE '10'
    END,
    a.pm_status_key = CASE
      WHEN a.pm_time IS NULL THEN NULL
      WHEN TIME(a.pm_time) < STR_TO_DATE(s.work_end_time, '%H:%i') THEN '12'
      ELSE '10'
    END,
    a.status_key = CASE
      WHEN a.am_time IS NOT NULL AND TIME(a.am_time) > STR_TO_DATE(s.work_start_time, '%H:%i') THEN '11'
      WHEN a.pm_time IS NOT NULL AND TIME(a.pm_time) < STR_TO_DATE(s.work_end_time, '%H:%i') THEN '12'
      ELSE '10'
    END;
