-- 第 7 期 - 预约线上会议（MySQL 8.x，可重复执行）
-- 会议管理的「预定会议」改为「预约线上会议」：不占物理会议室、免审批、自动生成会议号，
-- 可邀请参会人（非必填），受邀人在侧栏「线上参会」看到红色徽标，进页面即已读。
--
-- 与流程中心的「会议室预约申请」互不干扰：
-- 本脚本只放宽 aoa_meeting.room_id 并新增线上会议专属字段，
-- 流程中心走自己的审批流与会议室档案，功能与数据均不受影响。

-- ============ 1. 会议表：会议室可空 + 会议号 + 会议形式 ============
-- 1.1 线上会议没有物理房间，room_id 允许为空
SET @room_not_null = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_meeting'
    AND COLUMN_NAME = 'room_id' AND IS_NULLABLE = 'NO'
);
SET @ddl = IF(@room_not_null = 1,
  "ALTER TABLE `aoa_meeting` MODIFY COLUMN `room_id` BIGINT NULL COMMENT '会议室ID（线上会议为空）'",
  "SELECT 1");
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 1.2 会议号：OA-年月日-6位随机（去掉 I/O/0/1 等易混淆字符），全局唯一
SET @col_no = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_meeting' AND COLUMN_NAME = 'meeting_no'
);
SET @ddl = IF(@col_no = 0,
  "ALTER TABLE `aoa_meeting` ADD COLUMN `meeting_no` VARCHAR(32) NULL COMMENT '线上会议号，如 OA-20261014-K7F2QX' AFTER `meeting_id`",
  "SELECT 1");
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx_no = (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_meeting' AND INDEX_NAME = 'uk_meeting_no'
);
SET @ddl = IF(@idx_no = 0,
  "ALTER TABLE `aoa_meeting` ADD UNIQUE KEY `uk_meeting_no` (`meeting_no`)",
  "SELECT 1");
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 1.3 会议形式：OFFLINE 线下（占会议室） / ONLINE 线上
SET @col_mode = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_meeting' AND COLUMN_NAME = 'meeting_mode'
);
SET @ddl = IF(@col_mode = 0,
  "ALTER TABLE `aoa_meeting` ADD COLUMN `meeting_mode` VARCHAR(10) NOT NULL DEFAULT 'OFFLINE' COMMENT 'OFFLINE 线下会议室 / ONLINE 线上会议' AFTER `meeting_no`",
  "SELECT 1");
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ============ 2. 线上会议邀请表：徽标的数据源 ============
CREATE TABLE IF NOT EXISTS `aoa_meeting_invite` (
  `invite_id`   BIGINT      NOT NULL AUTO_INCREMENT,
  `meeting_id`  BIGINT      NOT NULL COMMENT '会议ID',
  `user_id`     BIGINT      NOT NULL COMMENT '受邀人',
  `status`      VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 未读 / READ 已读 / JOINED 已入会',
  `create_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`invite_id`),
  UNIQUE KEY `uk_meeting_user` (`meeting_id`, `user_id`),
  KEY `idx_invite_user` (`user_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='线上会议参会邀请（侧栏徽标数据源）';
