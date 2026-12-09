-- 考勤旷工判定与人事预警：新增旷工状态字典、考勤规则阈值与预警记录表
USE `oasys`;

DROP PROCEDURE IF EXISTS `migrate_attendance_absent_warning`;
DELIMITER $$
CREATE PROCEDURE `migrate_attendance_absent_warning`()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'absent_threshold_days') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `absent_threshold_days` INT NOT NULL DEFAULT 3 COMMENT '旷工预警阈值(天)' AFTER `enabled`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'absent_notify_enabled') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `absent_notify_enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '0关闭 1启用旷工预警' AFTER `absent_threshold_days`;
  END IF;
END$$
DELIMITER ;

CALL `migrate_attendance_absent_warning`();
DROP PROCEDURE IF EXISTS `migrate_attendance_absent_warning`;

CREATE TABLE IF NOT EXISTS `aoa_attendance_warning` (
  `warning_id`      BIGINT      NOT NULL AUTO_INCREMENT,
  `user_id`         BIGINT      NOT NULL COMMENT '被预警员工',
  `absent_days`     INT         NOT NULL DEFAULT 0 COMMENT '统计窗口内旷工天数',
  `threshold_days`  INT         NOT NULL DEFAULT 3 COMMENT '触发时的预警阈值',
  `stat_start_date` DATE        NOT NULL COMMENT '统计开始日期',
  `stat_end_date`   DATE        NOT NULL COMMENT '统计结束日期',
  `notice_id`       BIGINT      DEFAULT NULL COMMENT '下发的通知ID',
  `notice_sent`     TINYINT     NOT NULL DEFAULT 0 COMMENT '0未下发 1已下发通知',
  `create_time`     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`warning_id`),
  UNIQUE KEY `uk_warning_user_date` (`user_id`, `stat_end_date`),
  KEY `idx_warning_date` (`stat_end_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='考勤旷工预警记录（同一员工同一统计日只预警一次）';

UPDATE `aoa_attendance_setting`
SET `absent_threshold_days` = IFNULL(NULLIF(`absent_threshold_days`, 0), 3),
    `absent_notify_enabled` = IF(`absent_notify_enabled` = 0, 0, 1)
WHERE `setting_id` = 1;

-- 考勤状态字典：14=旷工
INSERT INTO `aoa_dict` (`dict_model`, `dict_key`, `dict_value`, `dict_color`, `sort_value`)
SELECT 'attend_status', '14', '旷工', '#F56C6C', 5
WHERE NOT EXISTS (SELECT 1 FROM `aoa_dict` WHERE `dict_model` = 'attend_status' AND `dict_key` = '14');
