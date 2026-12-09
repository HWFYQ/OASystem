-- Extend the global attendance rule without changing existing punch records.
USE `oasys`;

DROP PROCEDURE IF EXISTS `migrate_attendance_rule_management`;
DELIMITER $$
CREATE PROCEDURE `migrate_attendance_rule_management`()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'rule_name') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `rule_name` VARCHAR(100) NOT NULL DEFAULT '标准工作制' AFTER `work_end_time`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'work_days') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `work_days` VARCHAR(20) NOT NULL DEFAULT '1,2,3,4,5' COMMENT 'ISO星期：1周一至7周日' AFTER `rule_name`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'late_grace_minutes') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `late_grace_minutes` INT NOT NULL DEFAULT 0 COMMENT '迟到宽限分钟' AFTER `work_days`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'early_leave_grace_minutes') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `early_leave_grace_minutes` INT NOT NULL DEFAULT 0 COMMENT '早退宽限分钟' AFTER `late_grace_minutes`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting' AND COLUMN_NAME = 'enabled') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '0停用 1启用' AFTER `early_leave_grace_minutes`;
  END IF;
END$$
DELIMITER ;

CALL `migrate_attendance_rule_management`();
DROP PROCEDURE IF EXISTS `migrate_attendance_rule_management`;

UPDATE `aoa_attendance_setting`
SET `rule_name` = COALESCE(NULLIF(`rule_name`, ''), '标准工作制'),
    `work_days` = COALESCE(NULLIF(`work_days`, ''), '1,2,3,4,5'),
    `late_grace_minutes` = GREATEST(0, LEAST(120, `late_grace_minutes`)),
    `early_leave_grace_minutes` = GREATEST(0, LEAST(120, `early_leave_grace_minutes`)),
    `enabled` = IF(`enabled` = 0, 0, 1)
WHERE `setting_id` = 1;
