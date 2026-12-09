-- 打卡定位设置：把原来写死在 oa-cloud-attendance/application.yml 里的打卡位置参数
-- （开关/名称/中心经纬度/允许半径/无定位时是否拒绝）改为管理员在后台可配置，落库 aoa_attendance_setting。
-- yml 中的值仍作为"库里没配过"时的兜底默认值，保证升级前后行为一致。

USE `oasys`;

DROP PROCEDURE IF EXISTS `add_attendance_location_columns`;
DELIMITER $$
CREATE PROCEDURE `add_attendance_location_columns`()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting'
                   AND COLUMN_NAME = 'location_enabled') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `location_enabled` TINYINT NOT NULL DEFAULT 1 COMMENT '是否校验打卡位置：0否 1是' AFTER `check_out_end_time`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting'
                   AND COLUMN_NAME = 'location_name') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `location_name` VARCHAR(100) DEFAULT NULL COMMENT '打卡中心位置名称' AFTER `location_enabled`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting'
                   AND COLUMN_NAME = 'location_longitude') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `location_longitude` DOUBLE DEFAULT NULL COMMENT '打卡中心经度（WGS-84，与浏览器原生定位同坐标系）' AFTER `location_name`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting'
                   AND COLUMN_NAME = 'location_latitude') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `location_latitude` DOUBLE DEFAULT NULL COMMENT '打卡中心纬度（WGS-84，与浏览器原生定位同坐标系）' AFTER `location_longitude`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting'
                   AND COLUMN_NAME = 'location_radius_meters') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `location_radius_meters` INT NOT NULL DEFAULT 800 COMMENT '允许打卡的半径（米）' AFTER `location_latitude`;
  END IF;

  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_attendance_setting'
                   AND COLUMN_NAME = 'location_block_when_unavailable') THEN
    ALTER TABLE `aoa_attendance_setting`
      ADD COLUMN `location_block_when_unavailable` TINYINT NOT NULL DEFAULT 0 COMMENT '拿不到定位或精度不足时：0放行并标记未校验 1拒绝打卡' AFTER `location_radius_meters`;
  END IF;
END$$
DELIMITER ;

CALL `add_attendance_location_columns`();
DROP PROCEDURE `add_attendance_location_columns`;

-- 用原 yml 里的现网配置做初始化；只在从未配过坐标时写入，不覆盖管理员后续的修改
UPDATE `aoa_attendance_setting`
SET `location_enabled`              = 1,
    `location_name`                 = '湖南科技职业学院（天心校区北院）',
    `location_longitude`            = 112.98575,
    `location_latitude`             = 28.01056,
    `location_radius_meters`        = 800,
    `location_block_when_unavailable` = 0
WHERE `setting_id` = 1
  AND (`location_longitude` IS NULL OR `location_latitude` IS NULL);

-- 兼容没有设置行的环境：插入默认一条（幂等）
INSERT INTO `aoa_attendance_setting` (`setting_id`, `work_start_time`, `work_end_time`, `rule_name`, `work_days`,
                                      `late_grace_minutes`, `early_leave_grace_minutes`, `enabled`,
                                      `location_longitude`, `location_latitude`, `location_radius_meters`)
VALUES (1, '09:00', '18:00', '标准工作制', '1,2,3,4,5', 0, 0, 1, 112.98575, 28.01056, 800)
ON DUPLICATE KEY UPDATE `setting_id` = `setting_id`;
