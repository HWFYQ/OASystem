-- 用户/员工邮箱字段拆分：user_email/email 保留为公司邮箱，新增 personal_email/user_email 作为个人邮箱
-- 适用：已执行过历史初始化脚本的存量数据库（重复执行安全）
USE `oasys`;

-- 先更新现有列的注释语义
ALTER TABLE `aoa_user`
  MODIFY COLUMN `user_email` VARCHAR(255) DEFAULT NULL COMMENT '公司邮箱';

ALTER TABLE `aoa_employee`
  MODIFY COLUMN `email` VARCHAR(255) DEFAULT NULL COMMENT '公司邮箱';

-- aoa_user：新增个人邮箱
SET @has_user_personal := (SELECT COUNT(*) FROM information_schema.COLUMNS
                           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_user' AND COLUMN_NAME = 'personal_email');
SET @sql := IF(@has_user_personal = 0,
  'ALTER TABLE `aoa_user` ADD COLUMN `personal_email` VARCHAR(255) DEFAULT NULL COMMENT ''个人邮箱'' AFTER `user_email`',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- aoa_employee：新增个人邮箱
SET @has_emp_personal := (SELECT COUNT(*) FROM information_schema.COLUMNS
                          WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_employee' AND COLUMN_NAME = 'user_email');
SET @sql := IF(@has_emp_personal = 0,
  'ALTER TABLE `aoa_employee` ADD COLUMN `user_email` VARCHAR(255) DEFAULT NULL COMMENT ''个人邮箱'' AFTER `email`',
  'DO 0');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
