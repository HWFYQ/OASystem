-- 第 6 期 - 线上参会（MySQL 8.x，可重复执行）
-- 会议管理新增「线上参会」入口：浏览器 P2P 音视频会议（PeerJS 公共信令，零服务器），
-- 支持摄像头/麦克风/屏幕共享，主持人端可录音并一键转写生成 AI 会议纪要。

-- ============ 1. 菜单：线上参会（挂在「系统管理」下，与会议管理同级） ============
SET @exists = (
  SELECT COUNT(*) FROM `aoa_sys_menu` WHERE `menu_url` = 'system/meeting-live'
);
SET @sql = IF(@exists = 0,
  "INSERT INTO `aoa_sys_menu` (`menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`) "
  "VALUES ('线上参会', 'el-icon-video-camera', 'system/meeting-live', 2, 12, 2, 'MENU', 'true', 'meeting:assistant')",
  "UPDATE `aoa_sys_menu` SET `menu_name` = '线上参会', `is_show` = 'true', `sort_id` = 12 WHERE `menu_url` = 'system/meeting-live'");
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 菜单按角色授权（aoa_role_.menu_ids 是 JSON 数组）：
-- 给所有已拥有「会议管理」(menu 46) 的角色 + 系统管理员追加「线上参会」
UPDATE `aoa_sys_menu` SET `menu_icon` = 'VideoCamera' WHERE `menu_url` = 'system/meeting-live';
UPDATE `aoa_role_`
SET `menu_ids` = JSON_ARRAY_APPEND(`menu_ids`, '$', 71)
WHERE (JSON_CONTAINS(`menu_ids`, '46') OR `role_id` = 1)
  AND NOT JSON_CONTAINS(`menu_ids`, '71');

-- ============ 2. 会议增加录音/转写留痕字段（供第 3 步落盘用） ============
SET @col_rec = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_meeting' AND COLUMN_NAME = 'record_file'
);
SET @ddl1 = IF(@col_rec = 0,
  "ALTER TABLE `aoa_meeting` ADD COLUMN `record_file` VARCHAR(500) DEFAULT NULL COMMENT '会议录音文件（相对路径）' AFTER `minutes_content`",
  "SELECT 1");
PREPARE stmt FROM @ddl1; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_tr = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_meeting' AND COLUMN_NAME = 'transcript_text'
);
SET @ddl2 = IF(@col_tr = 0,
  "ALTER TABLE `aoa_meeting` ADD COLUMN `transcript_text` TEXT DEFAULT NULL COMMENT '会议录音转写文本' AFTER `record_file`",
  "SELECT 1");
PREPARE stmt FROM @ddl2; EXECUTE stmt; DEALLOCATE PREPARE stmt;
