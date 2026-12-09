-- 第 5 期 - 会议管理总览（MySQL 8.x，可重复执行）
-- 会议室信息 -> 会议管理：楼层档案 + 设备台账，会议助手的时间轴/冲突/会前台账并入同一页面。
-- 说明：只动会议室档案与设备台账；流程里的「会议室预定申请」仍走审批流，不并入会议总览。

-- ============ 1. 会议室加楼层 ============
SET @col_exists = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_meeting_room' AND COLUMN_NAME = 'floor_no'
);
SET @ddl = IF(@col_exists = 0,
  "ALTER TABLE `aoa_meeting_room` ADD COLUMN `floor_no` VARCHAR(20) DEFAULT NULL COMMENT '楼层（如 3F / B1）' AFTER `location`",
  "SELECT 1");
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 默认数据按位置里的房间号回填楼层（可在「会议管理 - 会议室档案」里改）
UPDATE `aoa_meeting_room`
SET `floor_no` = CASE `room_code`
  WHEN 'MR-0001' THEN '17F'
  WHEN 'MR-0002' THEN '3F'
  WHEN 'MR-0003' THEN '3F'
  WHEN 'MR-0004' THEN '1F'
  ELSE `floor_no`
END
WHERE `room_code` IN ('MR-0001','MR-0002','MR-0003','MR-0004') AND `is_deleted` = 0;

-- ============ 2. 会议室设备台账 ============
CREATE TABLE IF NOT EXISTS `aoa_meeting_room_device` (
  `device_id`      BIGINT       NOT NULL AUTO_INCREMENT,
  `room_id`        BIGINT       NOT NULL COMMENT '会议室ID',
  `device_type`    VARCHAR(60)  NOT NULL COMMENT '设备类型：投影仪/电视/电脑/麦克风/音响/遥控器/白板/视频会议终端',
  `device_name`    VARCHAR(80)  DEFAULT NULL COMMENT '设备名称，留空与类型相同',
  `total_count`    INT          NOT NULL DEFAULT 1 COMMENT '配备数量',
  `abnormal_count` INT          NOT NULL DEFAULT 0 COMMENT '异常数量',
  `status`         VARCHAR(20)  NOT NULL DEFAULT 'NORMAL' COMMENT 'NORMAL/ABNORMAL',
  `remark`         VARCHAR(200) DEFAULT NULL COMMENT '异常说明',
  `is_deleted`     TINYINT      NOT NULL DEFAULT 0,
  `create_by`      BIGINT       DEFAULT NULL,
  `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`      BIGINT       DEFAULT NULL,
  `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`device_id`),
  KEY `idx_device_room` (`room_id`, `is_deleted`),
  KEY `idx_device_type` (`device_type`, `is_deleted`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='会议室设备台账';

-- 用现有 devices（逗号分隔）初始化台账：每种设备一件
INSERT INTO `aoa_meeting_room_device`
  (`room_id`, `device_type`, `device_name`, `total_count`, `abnormal_count`, `status`, `create_by`)
SELECT r.`meeting_room_id`, jt.`device_type`, jt.`device_type`, 1, 0, 'NORMAL', 1
FROM `aoa_meeting_room` r
JOIN JSON_TABLE(
       CONCAT('["', REPLACE(IFNULL(r.`devices`, ''), ',', '","'), '"]'),
       '$[*]' COLUMNS (`device_type` VARCHAR(60) PATH '$')
     ) jt
WHERE r.`is_deleted` = 0
  AND IFNULL(r.`devices`, '') <> ''
  AND jt.`device_type` <> ''
  AND NOT EXISTS (
        SELECT 1 FROM `aoa_meeting_room_device` d
        WHERE d.`room_id` = r.`meeting_room_id` AND d.`is_deleted` = 0
      );

-- ============ 3. 菜单：会议室信息 -> 会议管理 ============
UPDATE `aoa_sys_menu`
SET `menu_name` = '会议管理', `sort_id` = 11
WHERE `menu_url` = 'system/meeting-rooms';

-- 会议助手的能力（时间轴 / 冲突检测 / AI 纪要）已合并进会议管理，原菜单收起
UPDATE `aoa_sys_menu`
SET `is_show` = 'false'
WHERE `menu_url` = 'system/meetings';
