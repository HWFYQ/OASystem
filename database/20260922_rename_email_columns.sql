-- 邮箱字段统一命名：公司邮箱 company_email / 个人邮箱 personal_mail（用户表与员工表保持一致）
-- 适用：存量数据库，重复执行安全
USE `oasys`;

-- aoa_user.user_email -> company_email
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_user' AND COLUMN_NAME = 'user_email');
SET @sql := IF(@c > 0,
  'ALTER TABLE `aoa_user` CHANGE COLUMN `user_email` `company_email` VARCHAR(255) DEFAULT NULL COMMENT ''公司邮箱''',
  'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- aoa_user.personal_email -> personal_mail
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_user' AND COLUMN_NAME = 'personal_email');
SET @sql := IF(@c > 0,
  'ALTER TABLE `aoa_user` CHANGE COLUMN `personal_email` `personal_mail` VARCHAR(255) DEFAULT NULL COMMENT ''个人邮箱''',
  'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- aoa_employee.email -> company_email
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_employee' AND COLUMN_NAME = 'email');
SET @sql := IF(@c > 0,
  'ALTER TABLE `aoa_employee` CHANGE COLUMN `email` `company_email` VARCHAR(255) DEFAULT NULL COMMENT ''公司邮箱''',
  'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- aoa_employee.user_email -> personal_mail
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'aoa_employee' AND COLUMN_NAME = 'user_email');
SET @sql := IF(@c > 0,
  'ALTER TABLE `aoa_employee` CHANGE COLUMN `user_email` `personal_mail` VARCHAR(255) DEFAULT NULL COMMENT ''个人邮箱''',
  'DO 0');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;
